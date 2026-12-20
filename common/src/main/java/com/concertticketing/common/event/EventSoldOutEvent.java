package com.concertticketing.common.event;

import static com.concertticketing.common.util.Require.notNull;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;

/** Etkinliğin tüm koltukları SOLD oldu; waiting room bekleyenlere SOLD_OUT göstermeye başlar. */
@Getter
public class EventSoldOutEvent {

    private final Long eventId;

    @JsonCreator
    public EventSoldOutEvent(@JsonProperty("eventId") Long eventId) {
        this.eventId = notNull(eventId, "eventId");
    }
}
