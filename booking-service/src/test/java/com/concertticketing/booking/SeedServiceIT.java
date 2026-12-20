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

    // paylaşılan test veritabanında yalnızca seed edilen etkinliğe bakılır
    static final String SEEDED_FROM = "from event_seats es join events e on e.id = es.event_id where e.name = 'Stadium Concert'";
    static final String SEEDED_SEATS = "select count(*) " + SEEDED_FROM;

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
        assertThat(count(SEEDED_SEATS)).isEqualTo(2000);
        assertThat(count("select count(*) from seats s join venues v on v.id = s.venue_id where v.name = 'Main Stadium'"))
                .isEqualTo(2000);
        assertThat(count("select count(distinct es.price_tier) " + SEEDED_FROM)).isEqualTo(5);
        assertThat(count("select count(*) " + SEEDED_FROM + " and es.status <> 'AVAILABLE'")).isZero();

        assertThat(seedService.seed()).isFalse();
        assertThat(count(SEEDED_SEATS)).isEqualTo(2000);
        assertThat(count("select count(*) from events where name = 'Stadium Concert'")).isEqualTo(1);
    }
}
