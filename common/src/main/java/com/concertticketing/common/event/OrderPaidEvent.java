package com.concertticketing.common.event;

import static com.concertticketing.common.util.Require.notBlank;
import static com.concertticketing.common.util.Require.notEmpty;
import static com.concertticketing.common.util.Require.notNull;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.List;
import lombok.Getter;

@Getter
public class OrderPaidEvent {

    private final Long orderId;
    private final Long eventId;
    private final String userId;
    private final String contactEmail;
    private final List<Long> seatIds;
    private final Integer totalCents;
    private final Instant paidAt;

    @JsonCreator
    public OrderPaidEvent(
            @JsonProperty("orderId") Long orderId,
            @JsonProperty("eventId") Long eventId,
            @JsonProperty("userId") String userId,
            @JsonProperty("contactEmail") String contactEmail,
            @JsonProperty("seatIds") List<Long> seatIds,
            @JsonProperty("totalCents") Integer totalCents,
            @JsonProperty("paidAt") Instant paidAt) {
        this.orderId = notNull(orderId, "orderId");
        this.eventId = notNull(eventId, "eventId");
        this.userId = notBlank(userId, "userId");
        this.contactEmail = contactEmail; // hold sırasında girilmemiş olabilir; e-posta servisi boşsa göndermez
        this.seatIds = List.copyOf(notEmpty(seatIds, "seatIds"));
        this.totalCents = notNull(totalCents, "totalCents");
        this.paidAt = notNull(paidAt, "paidAt");
    }
}
