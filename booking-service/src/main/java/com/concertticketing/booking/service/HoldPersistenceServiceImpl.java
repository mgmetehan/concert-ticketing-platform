package com.concertticketing.booking.service;

import com.concertticketing.booking.config.BookingProperties;
import com.concertticketing.booking.dto.OrderDto;
import com.concertticketing.booking.entity.Order;
import com.concertticketing.booking.entity.OrderStatus;
import com.concertticketing.booking.repository.EventSeatRepository;
import com.concertticketing.booking.repository.OrderRepository;
import com.concertticketing.common.exception.ValidationException;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class HoldPersistenceServiceImpl implements HoldPersistenceService {

    private final OrderRepository orderRepository;
    private final EventSeatRepository eventSeatRepository;
    private final SeatAllocationService seatAllocationService;
    private final BookingProperties properties;

    @Override
    @Transactional
    public OrderDto persistHold(long eventId, String userId, String idempotencyKey, String contactEmail,
                                List<Long> seatIds) {
        List<Integer> prices = eventSeatRepository.findPrices(eventId, seatIds);
        if (prices.size() != seatIds.size()) {
            throw new ValidationException("Unknown seat for this event");
        }
        Order order = new Order();
        order.setEventId(eventId);
        order.setUserId(userId);
        order.setStatus(OrderStatus.HELD);
        order.setSeatCount((short) seatIds.size());
        order.setTotalCents(prices.stream().mapToInt(Integer::intValue).sum());
        order.setContactEmail(contactEmail);
        order.setIdempotencyKey(idempotencyKey);
        Order saved = orderRepository.saveAndFlush(order);

        seatAllocationService.holdSeats(eventId, seatIds, saved.getId(), properties.getHold().getTtlSeconds());

        // bitiş zamanı koltuklara yazılan PostgreSQL now()'ından okunur (zaman otoritesi tek)
        Instant expiresAt = eventSeatRepository.findMaxHoldExpiry(saved.getId());
        orderRepository.updateHoldExpiresAt(saved.getId(), expiresAt);
        Order reloaded = orderRepository.findById(saved.getId()).orElseThrow();
        return new OrderDto(reloaded, seatIds);
    }
}
