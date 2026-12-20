package com.concertticketing.common.event;

import static com.concertticketing.common.util.Require.notBlank;
import static com.concertticketing.common.util.Require.notNull;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Her Kafka olayının zarfı; {@code eventId} tüketicide dedup anahtarıdır. */
@Getter
public class EventEnvelope {

    private final String eventId;
    private final String type;
    private final Instant occurredAt;
    private final JsonNode payload;

    @JsonCreator
    public EventEnvelope(@JsonProperty("eventId") String eventId,
                         @JsonProperty("type") String type,
                         @JsonProperty("occurredAt") Instant occurredAt,
                         @JsonProperty("payload") JsonNode payload) {
        this.eventId = notBlank(eventId, "eventId");
        this.type = notBlank(type, "type");
        this.occurredAt = notNull(occurredAt, "occurredAt");
        this.payload = notNull(payload, "payload");
    }

    public static EventEnvelope of(JsonMapper mapper, String type, Object payload, Instant occurredAt) {
        return new EventEnvelope(UUID.randomUUID().toString(), type, occurredAt, mapper.valueToTree(payload));
    }

    public <T> T payloadAs(JsonMapper mapper, Class<T> payloadType) {
        return mapper.treeToValue(payload, payloadType);
    }
}
