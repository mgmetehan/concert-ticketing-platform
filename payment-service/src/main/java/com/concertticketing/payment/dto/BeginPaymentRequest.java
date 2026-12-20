package com.concertticketing.payment.dto;

import com.concertticketing.common.util.Require;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;

/** booking-service {@code POST /internal/orders/{id}/begin-payment} gövdesi. */
@Getter
public class BeginPaymentRequest {

    private final String userId;

    @JsonCreator
    public BeginPaymentRequest(@JsonProperty("userId") String userId) {
        this.userId = Require.notBlank(userId, "userId");
    }
}
