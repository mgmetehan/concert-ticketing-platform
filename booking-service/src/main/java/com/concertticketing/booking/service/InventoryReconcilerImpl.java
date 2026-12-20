package com.concertticketing.booking.service;

import com.concertticketing.booking.config.BookingProperties;
import com.concertticketing.booking.repository.EventSeatRepository;
import com.concertticketing.booking.repository.HeldSeatView;
import com.concertticketing.booking.repository.SoldSeatView;
import com.concertticketing.booking.repository.redis.RedisSeatInventoryRepository;
import com.concertticketing.booking.repository.redis.RedisSeatInventoryRepository.RestoredHold;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryReconcilerImpl implements InventoryReconciler {

    private static final int CHUNK = 1000;

    private final EventSeatRepository eventSeatRepository;
    private final RedisSeatInventoryRepository inventory;
    private final BookingProperties properties;

    @Override
    @Transactional(readOnly = true)
    public int rebuild() {
        long graceMs = properties.getHold().getRedisGraceSeconds() * 1000L;
        List<RestoredHold> chunk = new ArrayList<>();
        int written = 0;
        for (HeldSeatView h : eventSeatRepository.findHeldSeatsForRebuild(graceMs)) {
            chunk.add(new RestoredHold(RedisSeatInventoryRepository.key(h.getEventId(), h.getSeatId()),
                    HoldIds.of(h.getUserId(), h.getIdempotencyKey()),
                    h.getTtlMs() == null ? null : Duration.ofMillis(h.getTtlMs())));
            written += flushIfFull(chunk);
        }
        written += flush(chunk);
        for (SoldSeatView s : eventSeatRepository.findSoldSeats()) {
            chunk.add(new RestoredHold(RedisSeatInventoryRepository.key(s.getEventId(), s.getSeatId()),
                    RedisSeatInventoryRepository.SOLD, null));
            written += flushIfFull(chunk);
        }
        written += flush(chunk);
        log.info("Inventory rebuild wrote {} keys", written);
        return written;
    }

    private int flushIfFull(List<RestoredHold> chunk) {
        return chunk.size() >= CHUNK ? flush(chunk) : 0;
    }

    private int flush(List<RestoredHold> chunk) {
        int n = chunk.size();
        inventory.restoreHolds(List.copyOf(chunk));
        chunk.clear();
        return n;
    }
}
