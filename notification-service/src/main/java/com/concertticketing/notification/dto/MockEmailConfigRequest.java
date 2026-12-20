package com.concertticketing.notification.dto;

import com.concertticketing.common.exception.ValidationException;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;

/** Boş bırakılan alan değişmez. */
@Getter
public class MockEmailConfigRequest {

    private final Double failRate;
    private final Long latencyMs;

    @JsonCreator
    public MockEmailConfigRequest(@JsonProperty("failRate") Double failRate, @JsonProperty("latencyMs") Long latencyMs) {
        if (failRate != null && (failRate < 0 || failRate > 1)) {
            throw new ValidationException("failRate must be within 0..1");
        }
        if (latencyMs != null && (latencyMs < 0 || latencyMs > 60_000)) {
            throw new ValidationException("latencyMs must be within 0..60000");
        }
        this.failRate = failRate;
        this.latencyMs = latencyMs;
    }
}
