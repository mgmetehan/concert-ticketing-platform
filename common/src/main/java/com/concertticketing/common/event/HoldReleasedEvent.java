package com.concertticketing.common.event;

import static com.concertticketing.common.util.Require.notBlank;
import static com.concertticketing.common.util.Require.notEmpty;
import static com.concertticketing.common.util.Require.notNull;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import lombok.Getter;

@Getter
public class HoldReleasedEvent {

    private final Long orderId;
    private final Long eventId;
    private final String userId;
    private final List<Long> seatIds;

    @JsonCreator
    public HoldReleasedEvent(
            @JsonProperty("orderId") Long orderId,
            @JsonProperty("eventId") Long eventId,
            @JsonProperty("userId") String userId,
            @JsonProperty("seatIds") List<Long> seatIds) {
        this.orderId = notNull(orderId, "orderId");
        this.eventId = notNull(eventId, "eventId");
        this.userId = notBlank(userId, "userId");
        this.seatIds = List.copyOf(notEmpty(seatIds, "seatIds"));
    }
}
