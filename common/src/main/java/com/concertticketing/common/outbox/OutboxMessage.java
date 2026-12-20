package com.concertticketing.common.outbox;

import lombok.Getter;

/** Outbox tablosundan okunan, henüz Kafka'ya taşınmamış satır. */
@Getter
public class OutboxMessage {

    private final long id;
    private final String aggregateId;
    private final String eventType;
    private final String payload;

    public OutboxMessage(long id, String aggregateId, String eventType, String payload) {
        this.id = id;
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.payload = payload;
    }
}
