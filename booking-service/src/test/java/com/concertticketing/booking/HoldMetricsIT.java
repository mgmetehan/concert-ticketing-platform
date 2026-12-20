package com.concertticketing.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.booking.support.AbstractIntegrationTest;
import com.concertticketing.booking.support.ApiClient;
import com.concertticketing.booking.support.TestDataFactory;
import com.concertticketing.common.util.SeatKeys;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

/** Zayıf nokta metrikleri: sonuç sayaçları, "Redis geçti PostgreSQL reddetti" ve order durum gauge'ları. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class HoldMetricsIT extends AbstractIntegrationTest {

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    MeterRegistry meters;
    @Autowired
    @Qualifier("inventoryRedisTemplate")
    StringRedisTemplate redis;

    ApiClient api;
    long eventId;
    List<Long> seats;

    @BeforeEach
    void setUp() {
        api = new ApiClient(port);
        TestDataFactory data = new TestDataFactory(jdbc);
        eventId = data.createEvent(10);
        seats = data.seatIds(eventId);
    }

    private double attempts(String result) {
        return meters.counter("hold.attempts", "result", result).count();
    }

    @Test
    void successRedisConflictAndReplayAreCounted() {
        double success = attempts("success");
        double redisConflict = attempts("redis_conflict");
        double replay = attempts("replay");

        api.hold(eventId, "a-" + eventId, "k1", List.of(seats.get(0)));
        api.hold(eventId, "a-" + eventId, "k1", List.of(seats.get(0)));                  // aynı key: replay
        api.hold(eventId, "b-" + eventId, "k2", List.of(seats.get(0)));                  // Redis reddeder

        assertThat(attempts("success") - success).isEqualTo(1);
        assertThat(attempts("replay") - replay).isEqualTo(1);
        assertThat(attempts("redis_conflict") - redisConflict).isEqualTo(1);
        assertThat(meters.timer("redis.lua.hold").count()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void redisPassedButPostgresRejectedIsCountedSeparately() {
        assertThat(api.hold(eventId, "a-" + eventId, "k1", List.of(seats.get(1))).status()).isEqualTo(201);
        redis.delete(SeatKeys.key(eventId, seats.get(1))); // Redis kaybı: anahtar yok, PostgreSQL'de HELD
        double pg = meters.counter("hold.pg.conflict").count();
        double attempts = attempts("pg_conflict");

        ApiClient.Resp res = api.hold(eventId, "b-" + eventId, "k2", List.of(seats.get(1)));

        assertThat(res.status()).isEqualTo(409);
        assertThat(meters.counter("hold.pg.conflict").count() - pg).isEqualTo(1);
        assertThat(attempts("pg_conflict") - attempts).isEqualTo(1);
    }

    @Test
    void ordersByStatusGaugesTrackTheDatabase() {
        double before = meters.get("orders.by.status").tag("status", "HELD").gauge().value();

        api.hold(eventId, "c-" + eventId, "k3", List.of(seats.get(2)));

        assertThat(meters.get("orders.by.status").tag("status", "HELD").gauge().value() - before).isEqualTo(1);
    }
}
