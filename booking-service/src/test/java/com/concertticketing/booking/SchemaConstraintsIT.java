package com.concertticketing.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.concertticketing.booking.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/** Değişmez kuralın veritabanı seviyesinde uygulandığını gösterir; her test rollback olur. */
@Transactional
class SchemaConstraintsIT extends AbstractIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    long eventId;
    long seatId;

    @BeforeEach
    void seed() {
        long venueId = jdbc.queryForObject("insert into venues(name) values ('Stadium') returning id", Long.class);
        seatId = jdbc.queryForObject(
                "insert into seats(venue_id, section, row_no, seat_no) values (?, 'A', 1, 1) returning id",
                Long.class, venueId);
        eventId = jdbc.queryForObject("insert into events(venue_id, name) values (?, 'Concert') returning id",
                Long.class, venueId);
    }

    private long insertOrder(String user, String status, String idemKey) {
        return jdbc.queryForObject("""
                insert into orders(event_id, user_id, status, seat_count, total_cents, idempotency_key)
                values (?, ?, ?, 1, 1000, ?) returning id""", Long.class, eventId, user, status, idemKey);
    }

    private void insertTicket(long orderId, String qr) {
        jdbc.update("insert into tickets(order_id, event_id, seat_id, user_id, qr_code) values (?, ?, ?, 'u1', ?)",
                orderId, eventId, seatId, qr);
    }

    @Test
    void secondTicketForSameEventSeatViolatesUnique() {
        long order = insertOrder("u1", "PAID", "k1");
        insertTicket(order, "qr-1");
        assertThatThrownBy(() -> insertTicket(order, "qr-2"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_tickets_event_seat");
    }

    @Test
    void secondActiveOrderPerUserAndEventViolatesPartialUnique() {
        insertOrder("u1", "HELD", "k1");
        assertThatThrownBy(() -> insertOrder("u1", "PAYMENT_PENDING", "k2"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_orders_active_per_user_event");
    }

    @Test
    void inactiveOrdersDoNotBlockANewActiveOrder() {
        insertOrder("u1", "EXPIRED", "k1");
        assertThatCode(() -> insertOrder("u1", "HELD", "k2")).doesNotThrowAnyException();
    }

    @Test
    void availableSeatWithOrderIdViolatesCheck() {
        long order = insertOrder("u1", "HELD", "k1");
        assertThatThrownBy(() -> jdbc.update("""
                insert into event_seats(event_id, seat_id, price_cents, status, order_id)
                values (?, ?, 5000, 'AVAILABLE', ?)""", eventId, seatId, order))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_event_seats_state");
    }

    @Test
    void consistentHeldSeatIsAccepted() {
        long order = insertOrder("u1", "HELD", "k1");
        jdbc.update("""
                insert into event_seats(event_id, seat_id, price_cents, status, order_id, hold_expires_at)
                values (?, ?, 5000, 'HELD', ?, now() + interval '10 minutes')""", eventId, seatId, order);
        assertThat(jdbc.queryForObject("select count(*) from event_seats where event_id = ?", Long.class, eventId))
                .isEqualTo(1);
    }

    @Test
    void duplicateIdempotencyKeyForSameUserViolatesUnique() {
        insertOrder("u1", "EXPIRED", "same-key");
        assertThatThrownBy(() -> insertOrder("u1", "EXPIRED", "same-key"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uq_orders_user_idempotency");
    }
}
