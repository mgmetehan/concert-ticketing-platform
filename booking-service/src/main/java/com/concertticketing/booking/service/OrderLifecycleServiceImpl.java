package com.concertticketing.booking.service;

import com.concertticketing.booking.dto.OrderDto;
import com.concertticketing.booking.entity.Order;
import com.concertticketing.booking.entity.OrderStatus;
import com.concertticketing.booking.outbox.OutboxWriter;
import com.concertticketing.booking.repository.EventSeatRepository;
import com.concertticketing.booking.repository.OrderRepository;
import com.concertticketing.booking.repository.redis.RedisSeatInventoryRepository;
import com.concertticketing.common.event.EventTypes;
import com.concertticketing.common.event.HoldExpiredEvent;
import com.concertticketing.common.event.HoldReleasedEvent;
import com.concertticketing.common.exception.ConflictException;
import com.concertticketing.common.exception.GoneException;
import com.concertticketing.common.exception.NotFoundException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class OrderLifecycleServiceImpl implements OrderLifecycleService {

    private static final String AGGREGATE = "order";

    private final OrderRepository orderRepository;
    private final EventSeatRepository eventSeatRepository;
    private final RedisSeatInventoryRepository inventory;
    private final OutboxWriter outbox;

    @Override
    @Transactional(noRollbackFor = GoneException.class)
    public OrderDto cancelHold(long orderId, String userId) {
        Order order = findOwned(orderId, userId);
        switch (order.getStatus()) {
            case CANCELLED:
                return new OrderDto(order, List.of());
            case EXPIRED:
                throw new GoneException("Hold already expired");
            case PAYMENT_PENDING:
            case PAID:
                throw new ConflictException("Order can no longer be released: " + order.getStatus());
            default:
                break;
        }
        if (expireHeldOrder(orderId)) {
            throw new GoneException("Hold expired");
        }
        if (orderRepository.transition(orderId, OrderStatus.HELD, OrderStatus.CANCELLED) == 0) {
            throw new ConflictException("Order state changed concurrently");
        }
        List<Long> seatIds = eventSeatRepository.findSeatIdsByOrderId(orderId);
        eventSeatRepository.releaseByOrder(orderId);
        outbox.append(AGGREGATE, String.valueOf(orderId), EventTypes.HOLD_RELEASED,
                new HoldReleasedEvent(orderId, order.getEventId(), userId, seatIds));
        inventory.release(order.getEventId(), seatIds, HoldIds.of(userId, order.getIdempotencyKey()));
        Order cancelled = orderRepository.findById(orderId).orElseThrow();
        return new OrderDto(cancelled, seatIds);
    }

    @Override
    @Transactional(readOnly = true)
    public OrderDto getOrder(long orderId, String userId) {
        Order order = findOwned(orderId, userId);
        return new OrderDto(order, eventSeatRepository.findSeatIdsByOrderId(orderId));
    }

    @Override
    @Transactional
    public boolean expireHeldOrder(long orderId) {
        if (orderRepository.expireIfStale(orderId) == 0) {
            return false;
        }
        Order order = orderRepository.findById(orderId).orElseThrow();
        List<Long> seatIds = eventSeatRepository.findSeatIdsByOrderId(orderId);
        eventSeatRepository.releaseByOrder(orderId);
        outbox.append(AGGREGATE, String.valueOf(orderId), EventTypes.HOLD_EXPIRED,
                new HoldExpiredEvent(orderId, order.getEventId(), order.getUserId(), seatIds));
        inventory.release(order.getEventId(), seatIds, HoldIds.of(order.getUserId(), order.getIdempotencyKey()));
        return true;
    }

    @Override
    @Transactional
    public void expireStaleHeldOrders(String userId, long eventId) {
        orderRepository.findStaleHeldIds(userId, eventId).forEach(this::expireHeldOrder);
    }

    /** Başkasının order'ı varlığı sızdırmasın diye 404 döner. */
    private Order findOwned(long orderId, String userId) {
        return orderRepository.findById(orderId)
                .filter(o -> o.getUserId().equals(userId))
                .orElseThrow(() -> new NotFoundException("Order not found: " + orderId));
    }
}
