package com.concertticketing.booking.support;

import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/** IT'ler için hızlı veri üretimi (JDBC). Her çağrı kendi etkinliğini yaratır, testler birbirine karışmaz. */
public class TestDataFactory {

    private final JdbcTemplate jdbc;

    public TestDataFactory(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return etkinlik id; koltuklar {@link #seatIds(long)} ile okunur */
    public long createEvent(int seatCount) {
        long venueId = jdbc.queryForObject("insert into venues(name) values ('Test Venue') returning id", Long.class);
        jdbc.update("""
                insert into seats(venue_id, section, row_no, seat_no)
                select ?, 'S' || lpad((g / 1000)::text, 2, '0'), (g % 1000) / 50 + 1, g % 50 + 1
                from generate_series(0, ? - 1) g""", venueId, seatCount);
        long eventId = jdbc.queryForObject("""
                insert into events(venue_id, name) values (?, 'Test Event') returning id""", Long.class, venueId);
        jdbc.update("""
                insert into event_seats(event_id, seat_id, price_tier, price_cents, status)
                select ?, id, 1, 5000, 'AVAILABLE' from seats where venue_id = ?""", eventId, venueId);
        return eventId;
    }

    public List<Long> seatIds(long eventId) {
        return jdbc.queryForList("select seat_id from event_seats where event_id = ? order by seat_id", Long.class,
                eventId);
    }

    public long createOrder(long eventId, String userId, String status, int seatCount) {
        return jdbc.queryForObject("""
                insert into orders(event_id, user_id, status, seat_count, total_cents, idempotency_key)
                values (?, ?, ?, ?, 5000, ?) returning id""", Long.class, eventId, userId, status, seatCount,
                "key-" + userId + "-" + System.nanoTime());
    }

    public String seatStatus(long eventId, long seatId) {
        return jdbc.queryForObject("select status from event_seats where event_id = ? and seat_id = ?", String.class,
                eventId, seatId);
    }

    public Long seatOrder(long eventId, long seatId) {
        return jdbc.queryForObject("select order_id from event_seats where event_id = ? and seat_id = ?", Long.class,
                eventId, seatId);
    }
}
