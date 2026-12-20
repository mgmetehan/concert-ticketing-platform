package com.concertticketing.common.messaging;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Tüketici dedup'ı: {@code processed_messages (consumer, message_id)} (CLAUDE.md §4.6). Çağıran, işi ve
 * {@link #markIfNew} çağrısını aynı transaction'da yapmalıdır; böylece iş geri alınırsa işaret de geri alınır.
 */
public class JdbcProcessedMessages {

    private final JdbcTemplate jdbc;

    public JdbcProcessedMessages(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return mesaj ilk kez görülüyorsa true (işaretlendi); daha önce işlendiyse false */
    public boolean markIfNew(String consumer, String messageId) {
        return jdbc.update("insert into processed_messages (consumer, message_id) values (?, ?) "
                + "on conflict do nothing", consumer, messageId) == 1;
    }

    public boolean exists(String consumer, String messageId) {
        Integer n = jdbc.queryForObject(
                "select count(*) from processed_messages where consumer = ? and message_id = ?",
                Integer.class, consumer, messageId);
        return n != null && n > 0;
    }
}
