package com.concertticketing.booking.service;

import com.concertticketing.booking.repository.SeedJdbcRepository;
import com.concertticketing.booking.seed.SeedProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Service
@RequiredArgsConstructor
public class SeedServiceImpl implements SeedService {

    static final String EVENT_NAME = "Stadium Concert";

    private final SeedJdbcRepository repository;
    private final SeedProperties properties;
    private final Clock clock;

    @Override
    @Transactional
    public boolean seed() {
        if (repository.eventExists(EVENT_NAME)) {
            log.info("Seed skipped: event already exists");
            return false;
        }
        int seatCount = properties.getSeatCount();
        Instant now = clock.instant();
        Instant saleStartsAt = properties.getSaleStartsAt() != null
                ? properties.getSaleStartsAt() : now.plus(Duration.ofDays(1));

        long venueId = repository.insertVenue("Main Stadium", "Istanbul");
        repository.insertSeats(venueId, seatCount);
        long eventId = repository.insertEvent(venueId, EVENT_NAME, "The Headliners",
                saleStartsAt.plus(Duration.ofDays(30)), saleStartsAt);
        int rows = repository.insertEventSeats(eventId, venueId, seatCount);
        log.info("Seeded event {} with {} seats", eventId, rows);
        return true;
    }
}
