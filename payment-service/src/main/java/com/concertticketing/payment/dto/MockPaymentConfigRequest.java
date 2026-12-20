package com.concertticketing.payment.dto;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;

/** Kısmi güncelleme: null alanlar mevcut değeri korur. */
@Getter
public class MockPaymentConfigRequest {

    private final Long latencyMs;
    private final Double failRate;
    private final Double timeoutRate;
    private final Double dropWebhookRate;
    private final Double duplicateWebhookRate;
    private final Long webhookDelayMs;
    private final Double statusUnknownRate;

    @JsonCreator
    public MockPaymentConfigRequest(@JsonProperty("latencyMs") Long latencyMs,
                                    @JsonProperty("failRate") Double failRate,
                                    @JsonProperty("timeoutRate") Double timeoutRate,
                                    @JsonProperty("dropWebhookRate") Double dropWebhookRate,
                                    @JsonProperty("duplicateWebhookRate") Double duplicateWebhookRate,
                                    @JsonProperty("webhookDelayMs") Long webhookDelayMs,
                                    @JsonProperty("statusUnknownRate") Double statusUnknownRate) {
        requireRate(failRate, "failRate");
        requireRate(timeoutRate, "timeoutRate");
        requireRate(dropWebhookRate, "dropWebhookRate");
        requireRate(duplicateWebhookRate, "duplicateWebhookRate");
        requireRate(statusUnknownRate, "statusUnknownRate");
        if ((latencyMs != null && latencyMs < 0) || (webhookDelayMs != null && webhookDelayMs < 0)) {
            throw new IllegalArgumentException("latencyMs and webhookDelayMs must be >= 0");
        }
        this.latencyMs = latencyMs;
        this.failRate = failRate;
        this.timeoutRate = timeoutRate;
        this.dropWebhookRate = dropWebhookRate;
        this.duplicateWebhookRate = duplicateWebhookRate;
        this.webhookDelayMs = webhookDelayMs;
        this.statusUnknownRate = statusUnknownRate;
    }

    private static void requireRate(Double v, String name) {
        if (v != null && (v < 0 || v > 1)) {
            throw new IllegalArgumentException(name + " must be between 0 and 1");
        }
    }
}
