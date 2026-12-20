package com.concertticketing.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.booking.service.SeedService;
import com.concertticketing.booking.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = "seed.event.seat-count=2000")
class SeedServiceIT extends AbstractIntegrationTest {

    @Autowired
    SeedService seedService;
    @Autowired
    JdbcTemplate jdbc;

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }

    @Test
    void seedIsIdempotentAndWritesSeatsInFiveTiers() {
        assertThat(seedService.seed()).isTrue();
        assertThat(count("select count(*) from event_seats")).isEqualTo(2000);
        assertThat(count("select count(*) from seats")).isEqualTo(2000);
        assertThat(count("select count(distinct price_tier) from event_seats")).isEqualTo(5);
        assertThat(count("select count(distinct section) from seats")).isEqualTo(2);
        assertThat(count("select count(*) from event_seats where status <> 'AVAILABLE'")).isZero();

        assertThat(seedService.seed()).isFalse();
        assertThat(count("select count(*) from event_seats")).isEqualTo(2000);
        assertThat(count("select count(*) from events")).isEqualTo(1);
    }
}
