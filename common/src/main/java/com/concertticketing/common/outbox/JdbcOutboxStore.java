package com.concertticketing.common.outbox;

import java.util.Collection;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/** booking_db ve payment_db'deki aynı yapılı {@code outbox} tablosu için OutboxStore. */
public class JdbcOutboxStore implements OutboxStore {

    private final JdbcTemplate jdbc;

    public JdbcOutboxStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<OutboxMessage> lockUnpublished(int limit) {
        return jdbc.query("""
                select id, aggregate_id, event_type, payload::text as payload from outbox
                 where published_at is null order by id limit ? for update skip locked""",
                (rs, i) -> new OutboxMessage(rs.getLong("id"), rs.getString("aggregate_id"),
                        rs.getString("event_type"), rs.getString("payload")), limit);
    }

    @Override
    public void markPublished(Collection<Long> ids) {
        if (ids.isEmpty()) {
            return;
        }
        jdbc.update("update outbox set published_at = now() where id = any (?)",
                ps -> ps.setArray(1, ps.getConnection().createArrayOf("bigint", ids.toArray())));
    }

    @Override
    public long countUnpublished() {
        Long n = jdbc.queryForObject("select count(*) from outbox where published_at is null", Long.class);
        return n == null ? 0 : n;
    }
}
