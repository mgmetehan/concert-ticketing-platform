package com.concertticketing.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.booking.repository.redis.RedisSeatInventoryRepository;
import com.concertticketing.booking.service.HoldSweepService;
import com.concertticketing.booking.support.AbstractIntegrationTest;
import com.concertticketing.booking.support.ApiClient;
import com.concertticketing.booking.support.TestDataFactory;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SweeperIT extends AbstractIntegrationTest {

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    HoldSweepService sweeper;
    @Autowired
    RedisSeatInventoryRepository inventory;

    ApiClient api;
    TestDataFactory data;
    long eventId;
    List<Long> seats;

    @BeforeEach
    void setUp() {
        api = new ApiClient(port);
        data = new TestDataFactory(jdbc);
        eventId = data.createEvent(10);
        seats = data.seatIds(eventId);
    }

    private void expireInPlace(long orderId) {
        jdbc.update("update orders set hold_expires_at = now() - interval '1 minute' where id = ?", orderId);
        jdbc.update("update event_seats set hold_expires_at = now() - interval '1 minute' where order_id = ?", orderId);
    }

    private String orderStatus(long orderId) {
        return jdbc.queryForObject("select status from orders where id = ?", String.class, orderId);
    }

    @Test
    void expiredHeldOrderBecomesExpiredAndSeatsSellableAgain() {
        String alice = "alice-" + eventId;
        long orderId = api.hold(eventId, alice, "k1", seats.subList(0, 2)).orderId();
        expireInPlace(orderId);

        int closed = sweeper.sweepExpiredHolds();

        assertThat(closed).isPositive();
        assertThat(orderStatus(orderId)).isEqualTo("EXPIRED");
        assertThat(data.seatStatus(eventId, seats.get(0))).isEqualTo("AVAILABLE");
        assertThat(inventory.get(eventId, seats.get(0))).isNull();
        assertThat(jdbc.queryForObject("select count(*) from outbox where event_type = 'HoldExpired' and aggregate_id = ?",
                Long.class, String.valueOf(orderId))).isEqualTo(1);
        assertThat(api.hold(eventId, "bob-" + eventId, "k1", List.of(seats.get(0))).status()).isEqualTo(201);
    }

    @Test
    void sweeperLeavesPaymentPendingAndUnexpiredOrdersAlone() {
        long pending = api.hold(eventId, "carol-" + eventId, "k1", List.of(seats.get(0))).orderId();
        long fresh = api.hold(eventId, "dave-" + eventId, "k1", List.of(seats.get(1))).orderId();
        expireInPlace(pending);
        jdbc.update("update orders set status = 'PAYMENT_PENDING' where id = ?", pending);

        sweeper.sweepExpiredHolds();

        assertThat(orderStatus(pending)).isEqualTo("PAYMENT_PENDING");
        assertThat(data.seatStatus(eventId, seats.get(0))).isEqualTo("HELD");
        assertThat(orderStatus(fresh)).isEqualTo("HELD");
    }

    @Test
    void sweepingTwiceIsHarmless() {
        long orderId = api.hold(eventId, "erin-" + eventId, "k1", List.of(seats.get(0))).orderId();
        expireInPlace(orderId);
        sweeper.sweepExpiredHolds();
        sweeper.sweepExpiredHolds();

        assertThat(jdbc.queryForObject("select count(*) from outbox where event_type = 'HoldExpired' and aggregate_id = ?",
                Long.class, String.valueOf(orderId))).isEqualTo(1);
    }
}
