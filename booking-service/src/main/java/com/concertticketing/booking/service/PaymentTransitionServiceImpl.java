package com.concertticketing.booking.service;

import com.concertticketing.booking.dto.PaymentStartDto;
import com.concertticketing.booking.entity.Order;
import com.concertticketing.booking.entity.OrderStatus;
import com.concertticketing.booking.repository.EventSeatRepository;
import com.concertticketing.booking.repository.OrderRepository;
import com.concertticketing.booking.repository.redis.RedisSeatInventoryRepository;
import com.concertticketing.common.exception.ConflictException;
import com.concertticketing.common.exception.GoneException;
import com.concertticketing.common.exception.NotFoundException;
import java.time.Duration;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentTransitionServiceImpl implements PaymentTransitionService {

    /** PAYMENT_PENDING koltuğu Redis'te de bırakılmaz (CLAUDE.md §4.3); PG gerçeği tutar. */
    private static final Duration FROZEN_TTL = Duration.ofDays(36_500);

    private final OrderRepository orderRepository;
    private final EventSeatRepository eventSeatRepository;
    private final RedisSeatInventoryRepository inventory;
    private final PlatformTransactionManager transactionManager;

    @Override
    public PaymentStartDto beginPayment(long orderId, String userId) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        Order order = tx.execute(status -> transitionInTx(orderId, userId));
        if (order.getStatus() == OrderStatus.PAYMENT_PENDING) {
            freezeRedis(order);
        }
        return new PaymentStartDto(order);
    }

    private Order transitionInTx(long orderId, String userId) {
        Order order = orderRepository.findById(orderId)
                .filter(o -> o.getUserId().equals(userId))
                .orElseThrow(() -> new NotFoundException("Order not found: " + orderId));
        switch (order.getStatus()) {
            case PAYMENT_PENDING:
                return order;
            case EXPIRED:
                throw new GoneException("Hold expired");
            case PAID:
            case CANCELLED:
                throw new ConflictException("Order cannot be paid: " + order.getStatus());
            default:
                break;
        }
        if (orderRepository.beginPayment(orderId) == 0) {
            // CAS kaybı: süre doldu (sweeper henüz EXPIRED yapmamış olabilir) ya da durum değişti
            throw new GoneException("Hold expired");
        }
        eventSeatRepository.freezeHold(orderId);
        return orderRepository.findById(orderId).orElseThrow();
    }

    private void freezeRedis(Order order) {
        List<Long> seatIds = eventSeatRepository.findSeatIdsByOrderId(order.getId());
        try {
            inventory.confirmHold(order.getEventId(), seatIds, HoldIds.of(order.getUserId(), order.getIdempotencyKey()),
                    FROZEN_TTL);
        } catch (RuntimeException e) {
            // Redis yalnızca hızlandırıcıdır: PG'de koltuk dondurulmuştur, rebuild düzeltir
            log.warn("Redis freeze failed for order {}: {}", order.getId(), e.toString());
        }
    }
}
