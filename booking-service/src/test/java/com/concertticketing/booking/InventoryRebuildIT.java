package com.concertticketing.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.booking.repository.redis.RedisSeatInventoryRepository;
import com.concertticketing.booking.support.AbstractIntegrationTest;
import com.concertticketing.booking.support.ApiClient;
import com.concertticketing.booking.support.TestDataFactory;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class InventoryRebuildIT extends AbstractIntegrationTest {

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    RedisSeatInventoryRepository inventory;
    @Autowired
    @Qualifier("inventoryRedisTemplate")
    StringRedisTemplate redis;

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

    private long ttlMs(long seatId) {
        return redis.getExpire(RedisSeatInventoryRepository.key(eventId, seatId), TimeUnit.MILLISECONDS);
    }

    @Test
    void rebuildRestoresHeldAndSoldSeatsAfterFlushAll() {
        String alice = "alice-" + eventId;
        long held = api.hold(eventId, alice, "k1", seats.subList(0, 2)).orderId();
        // satılmış koltuk: PAID order + SOLD koltuk
        long paid = data.createOrder(eventId, "bob-" + eventId, "PAID", 1);
        jdbc.update("update event_seats set status = 'SOLD', order_id = ? where event_id = ? and seat_id = ?",
                paid, eventId, seats.get(5));
        // süresi dolmuş ama süpürülmemiş hold: Redis'e yazılmamalı
        long stale = data.createOrder(eventId, "carol-" + eventId, "HELD", 1);
        jdbc.update("""
                update event_seats set status = 'HELD', order_id = ?, hold_expires_at = now() - interval '1 minute'
                where event_id = ? and seat_id = ?""", stale, eventId, seats.get(6));
        // ödeme bekleyen: süresiz yazılmalı
        long pending = data.createOrder(eventId, "dave-" + eventId, "PAYMENT_PENDING", 1);
        jdbc.update("""
                update event_seats set status = 'HELD', order_id = ?, hold_expires_at = now() + interval '100 years'
                where event_id = ? and seat_id = ?""", pending, eventId, seats.get(7));

        redis.execute((RedisCallback<Object>) c -> {
            c.serverCommands().flushAll();
            return null;
        });
        assertThat(inventory.get(eventId, seats.get(0))).isNull();

        String token = "test-internal-token";
        assertThat(api.internalPost("/internal/admin/rebuild-inventory", null).status()).isEqualTo(401);
        assertThat(api.internalPost("/internal/admin/rebuild-inventory", token).status()).isEqualTo(200);

        assertThat(inventory.get(eventId, seats.get(0))).isEqualTo(alice + ":k1");
        assertThat(inventory.get(eventId, seats.get(1))).isEqualTo(alice + ":k1");
        assertThat(ttlMs(seats.get(0))).isBetween(590_000L, 605_000L); // kalan süre + grace
        assertThat(inventory.get(eventId, seats.get(5))).isEqualTo("SOLD");
        assertThat(ttlMs(seats.get(5))).isEqualTo(-1L);
        assertThat(inventory.get(eventId, seats.get(6))).isNull();
        assertThat(inventory.get(eventId, seats.get(7))).isEqualTo("dave-" + eventId + ":" + jdbc.queryForObject(
                "select idempotency_key from orders where id = ?", String.class, pending));
        assertThat(ttlMs(seats.get(7))).isEqualTo(-1L);
        assertThat(held).isPositive();
    }
}
