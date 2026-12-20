package com.concertticketing.booking.dto;

import com.concertticketing.common.util.Require;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;

@Getter
public class BeginPaymentRequest {

    private final String userId;

    @JsonCreator
    public BeginPaymentRequest(@JsonProperty("userId") String userId) {
        this.userId = Require.notBlank(userId, "userId");
    }
}
