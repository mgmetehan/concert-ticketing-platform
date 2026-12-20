package com.concertticketing.common.outbox;

import com.concertticketing.common.event.EventEnvelope;
import java.time.Clock;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/** Olayı {@code EventEnvelope} olarak, çağıranın transaction'ında outbox'a yazar (JDBC; JPA entity gerekmez). */
public class JdbcOutboxWriter {

    private final JdbcTemplate jdbc;
    private final JsonMapper mapper;
    private final Clock clock;

    public JdbcOutboxWriter(JdbcTemplate jdbc, JsonMapper mapper, Clock clock) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.clock = clock;
    }

    public void append(String aggregateType, String aggregateId, String eventType, Object payload) {
        String json = mapper.writeValueAsString(EventEnvelope.of(mapper, eventType, payload, clock.instant()));
        jdbc.update("insert into outbox (aggregate_type, aggregate_id, event_type, payload) values (?, ?, ?, ?::jsonb)",
                aggregateType, aggregateId, eventType, json);
    }
}
