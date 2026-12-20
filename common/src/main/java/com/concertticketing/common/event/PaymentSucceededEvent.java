package com.concertticketing.common.event;

import static com.concertticketing.common.util.Require.notBlank;
import static com.concertticketing.common.util.Require.notEmpty;
import static com.concertticketing.common.util.Require.notNull;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;

@Getter
public class PaymentSucceededEvent {

    private final Long paymentId;
    private final Long orderId;
    private final String providerRef;
    private final Integer amountCents;

    @JsonCreator
    public PaymentSucceededEvent(
            @JsonProperty("paymentId") Long paymentId,
            @JsonProperty("orderId") Long orderId,
            @JsonProperty("providerRef") String providerRef,
            @JsonProperty("amountCents") Integer amountCents) {
        this.paymentId = notNull(paymentId, "paymentId");
        this.orderId = notNull(orderId, "orderId");
        this.providerRef = notBlank(providerRef, "providerRef");
        this.amountCents = notNull(amountCents, "amountCents");
    }
}
