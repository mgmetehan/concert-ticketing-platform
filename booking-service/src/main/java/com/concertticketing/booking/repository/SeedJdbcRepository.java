package com.concertticketing.booking.repository;

import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Seed için toplu yazımlar: koltuklar ve event_seats tek INSERT ... SELECT generate_series ile yazılır. */
@Repository
@RequiredArgsConstructor
public class SeedJdbcRepository {

    static final int SEATS_PER_ROW = 50;
    static final int ROWS_PER_SECTION = 20;

    private final JdbcTemplate jdbc;

    public boolean eventExists(String name) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from events where name = ?)",
                Boolean.class, name));
    }

    public long insertVenue(String name, String city) {
        return jdbc.queryForObject("insert into venues(name, city) values (?, ?) returning id", Long.class, name, city);
    }

    /** seatCount koltuk: bölüm başına 20 sıra x 50 koltuk (50.000 koltuk = 50 bölüm). */
    public void insertSeats(long venueId, int seatCount) {
        jdbc.update("""
                insert into seats(venue_id, section, row_no, seat_no)
                select ?, 'S' || lpad((g / ?)::text, 2, '0'), (g % ?) / ? + 1, g % ? + 1
                from generate_series(0, ? - 1) g""",
                venueId, SEATS_PER_ROW * ROWS_PER_SECTION, SEATS_PER_ROW * ROWS_PER_SECTION, SEATS_PER_ROW,
                SEATS_PER_ROW, seatCount);
    }

    public long insertEvent(long venueId, String name, String artist, Instant startsAt, Instant saleStartsAt) {
        return jdbc.queryForObject("""
                insert into events(venue_id, name, artist, starts_at, sale_starts_at)
                values (?, ?, ?, ?, ?) returning id""", Long.class,
                venueId, name, artist, java.sql.Timestamp.from(startsAt), java.sql.Timestamp.from(saleStartsAt));
    }

    /** 5 fiyat kademesi: koltuk sırasına göre eşit paylaştırılır (kademe 1 en pahalı). */
    public int insertEventSeats(long eventId, long venueId, int seatCount) {
        return jdbc.update("""
                insert into event_seats(event_id, seat_id, price_tier, price_cents, status)
                select ?, s.id, t.tier, (array[15000, 12000, 9000, 6000, 3000])[t.tier], 'AVAILABLE'
                from (select id, row_number() over (order by id) - 1 as ord from seats where venue_id = ?) s
                cross join lateral (select least(5, (s.ord * 5 / ?)::int + 1)::smallint as tier) t""",
                eventId, venueId, seatCount);
    }
}
