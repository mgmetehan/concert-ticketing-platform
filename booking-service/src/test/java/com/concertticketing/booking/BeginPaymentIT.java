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
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class BeginPaymentIT extends AbstractIntegrationTest {

    static final String TOKEN = "test-internal-token";

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    HoldSweepService sweeper;
    @Autowired
    StringRedisTemplate inventoryRedisTemplate;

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

    private ApiClient.Resp begin(long orderId, String user, String token) {
        return api.send("POST", "/internal/orders/" + orderId + "/begin-payment", null, null,
                "{\"userId\":\"" + user + "\"}", token);
    }

    private String orderStatus(long orderId) {
        return jdbc.queryForObject("select status from orders where id = ?", String.class, orderId);
    }

    @Test
    void heldOrderBecomesPaymentPendingAndSweeperLeavesItAlone() {
        String alice = "alice-" + eventId;
        long orderId = api.hold(eventId, alice, "k1", seats.subList(0, 2)).orderId();

        ApiClient.Resp res = begin(orderId, alice, TOKEN);

        assertThat(res.status()).isEqualTo(200);
        assertThat(res.data().path("status").asText()).isEqualTo("PAYMENT_PENDING");
        assertThat(res.data().path("totalCents").asInt()).isEqualTo(10_000);
        assertThat(orderStatus(orderId)).isEqualTo("PAYMENT_PENDING");
        // koltuk süresi fiilen sonsuz; Redis anahtarı çok uzun TTL'e çekildi
        assertThat(jdbc.queryForObject("""
                select min(hold_expires_at) > now() + interval '1 year' from event_seats where order_id = ?""",
                Boolean.class, orderId)).isTrue();
        Long ttl = inventoryRedisTemplate.getExpire(RedisSeatInventoryRepository.key(eventId, seats.get(0)));
        assertThat(ttl).isGreaterThan(86_400L * 365);

        sweeper.sweepExpiredHolds();
        assertThat(orderStatus(orderId)).isEqualTo("PAYMENT_PENDING");
        assertThat(data.seatStatus(eventId, seats.get(0))).isEqualTo("HELD");
        // idempotent
        assertThat(begin(orderId, alice, TOKEN).status()).isEqualTo(200);
    }

    @Test
    void expiredHoldIs410AndStaysSweepable() {
        String bob = "bob-" + eventId;
        long orderId = api.hold(eventId, bob, "k1", List.of(seats.get(0))).orderId();
        jdbc.update("update orders set hold_expires_at = now() - interval '1 minute' where id = ?", orderId);
        jdbc.update("update event_seats set hold_expires_at = now() - interval '1 minute' where order_id = ?", orderId);

        assertThat(begin(orderId, bob, TOKEN).status()).isEqualTo(410);
        assertThat(orderStatus(orderId)).isEqualTo("HELD");
        sweeper.sweepExpiredHolds();
        assertThat(orderStatus(orderId)).isEqualTo("EXPIRED");
        assertThat(begin(orderId, bob, TOKEN).status()).isEqualTo(410);
    }

    @Test
    void foreignUserTokenAndTerminalStatesAreRejected() {
        String carol = "carol-" + eventId;
        long orderId = api.hold(eventId, carol, "k1", List.of(seats.get(0))).orderId();

        assertThat(begin(orderId, "mallory", TOKEN).status()).isEqualTo(404);
        assertThat(begin(orderId, carol, null).status()).isEqualTo(401);
        api.release(orderId, carol);
        assertThat(begin(orderId, carol, TOKEN).status()).isEqualTo(409);
    }
}
