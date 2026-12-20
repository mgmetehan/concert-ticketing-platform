package com.concertticketing.booking.outbox;

import com.concertticketing.booking.entity.OutboxEvent;
import com.concertticketing.booking.repository.OutboxEventRepository;
import com.concertticketing.common.event.EventEnvelope;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Olayı iş verisiyle aynı transaction'da outbox'a yazar (çağıranın transaction'ına katılır). */
@Component
@RequiredArgsConstructor
public class OutboxWriter {

    private final OutboxEventRepository outboxRepository;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    public void append(String aggregateType, String aggregateId, String eventType, Object payload) {
        EventEnvelope envelope = EventEnvelope.of(jsonMapper, eventType, payload, clock.instant());
        OutboxEvent row = new OutboxEvent();
        row.setAggregateType(aggregateType);
        row.setAggregateId(aggregateId);
        row.setEventType(eventType);
        row.setPayload(jsonMapper.writeValueAsString(envelope));
        outboxRepository.save(row);
    }
}
