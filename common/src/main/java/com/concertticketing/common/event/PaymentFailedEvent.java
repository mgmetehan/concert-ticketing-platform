package com.concertticketing.common.event;

import static com.concertticketing.common.util.Require.notBlank;
import static com.concertticketing.common.util.Require.notEmpty;
import static com.concertticketing.common.util.Require.notNull;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;

@Getter
public class PaymentFailedEvent {

    private final Long paymentId;
    private final Long orderId;
    private final String reason;

    @JsonCreator
    public PaymentFailedEvent(
            @JsonProperty("paymentId") Long paymentId,
            @JsonProperty("orderId") Long orderId,
            @JsonProperty("reason") String reason) {
        this.paymentId = notNull(paymentId, "paymentId");
        this.orderId = notNull(orderId, "orderId");
        this.reason = notBlank(reason, "reason");
    }
}
