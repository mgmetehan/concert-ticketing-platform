package com.concertticketing.booking.service;

import com.concertticketing.booking.repository.EventSeatRepository;
import com.concertticketing.common.exception.ConflictException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class SeatAllocationServiceImpl implements SeatAllocationService {

    private final EventSeatRepository eventSeatRepository;

    @Override
    @Transactional
    public void holdSeats(long eventId, Collection<Long> seatIds, long orderId, int ttlSeconds) {
        int updated = eventSeatRepository.holdSeats(eventId, seatIds, orderId, ttlSeconds);
        if (updated != seatIds.size()) {
            // aynı transaction'da okunur; fırlatılan exception tüm güncellemeyi geri alır
            List<Long> unavailable = eventSeatRepository.findUnavailableSeatIds(eventId, seatIds, orderId);
            throw new ConflictException("Seats not available", Map.of("unavailableSeatIds", unavailable));
        }
    }
}
