package com.concertticketing.payment.dto;

import com.concertticketing.common.util.Require;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;

/** booking-service begin-payment yanıtının ödeme için gereken kısmı. */
@Getter
@JsonIgnoreProperties(ignoreUnknown = true)
public class PaymentStartResponse {

    private final Long orderId;
    private final int totalCents;

    @JsonCreator
    public PaymentStartResponse(@JsonProperty("orderId") Long orderId, @JsonProperty("totalCents") int totalCents) {
        this.orderId = Require.notNull(orderId, "orderId");
        this.totalCents = totalCents;
    }
}
