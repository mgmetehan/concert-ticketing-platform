package com.concertticketing.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.concertticketing.booking.service.SeatAllocationService;
import com.concertticketing.booking.support.AbstractIntegrationTest;
import com.concertticketing.booking.support.TestDataFactory;
import com.concertticketing.common.exception.ConflictException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class EventSeatCasIT extends AbstractIntegrationTest {

    static final int TTL = 600;

    @Autowired
    SeatAllocationService allocation;
    @Autowired
    JdbcTemplate jdbc;

    TestDataFactory data;
    long eventId;
    List<Long> seats;

    @BeforeEach
    void setUp() {
        data = new TestDataFactory(jdbc);
        eventId = data.createEvent(10);
        seats = data.seatIds(eventId);
    }

    @Test
    void oneOfHundredThreadsWinsTheSameSeatWithPostgresOnly() throws Exception {
        int threads = 100;
        List<Long> orders = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            orders.add(data.createOrder(eventId, "user-" + i, "HELD", 1));
        }
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger winners = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (long orderId : orders) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                try {
                    allocation.holdSeats(eventId, List.of(seats.get(0)), orderId, TTL);
                    winners.incrementAndGet();
                } catch (ConflictException expected) {
                    // kaybeden
                }
                return null;
            }));
        }
        ready.await();
        go.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        assertThat(winners.get()).isEqualTo(1);
        assertThat(data.seatStatus(eventId, seats.get(0))).isEqualTo("HELD");
    }

    @Test
    void expiredHoldCanBeTakenByAnotherOrder() {
        long oldOrder = data.createOrder(eventId, "old", "HELD", 1);
        jdbc.update("""
                update event_seats set status = 'HELD', order_id = ?, hold_expires_at = now() - interval '1 minute'
                where event_id = ? and seat_id = ?""", oldOrder, eventId, seats.get(0));
        long newOrder = data.createOrder(eventId, "new", "HELD", 1);

        allocation.holdSeats(eventId, List.of(seats.get(0)), newOrder, TTL);

        assertThat(data.seatOrder(eventId, seats.get(0))).isEqualTo(newOrder);
    }

    @Test
    void conflictOnOneOfFourSeatsChangesNone() {
        long otherOrder = data.createOrder(eventId, "other", "HELD", 1);
        allocation.holdSeats(eventId, List.of(seats.get(2)), otherOrder, TTL);
        long myOrder = data.createOrder(eventId, "me", "HELD", 4);

        assertThatThrownBy(() -> allocation.holdSeats(eventId, seats.subList(0, 4), myOrder, TTL))
                .isInstanceOfSatisfying(ConflictException.class, e ->
                        assertThat(e.getDetails().get("unavailableSeatIds")).isEqualTo(List.of(seats.get(2))));

        assertThat(data.seatStatus(eventId, seats.get(0))).isEqualTo("AVAILABLE");
        assertThat(data.seatStatus(eventId, seats.get(1))).isEqualTo("AVAILABLE");
        assertThat(data.seatStatus(eventId, seats.get(3))).isEqualTo("AVAILABLE");
        assertThat(data.seatOrder(eventId, seats.get(2))).isEqualTo(otherOrder);
    }
}
