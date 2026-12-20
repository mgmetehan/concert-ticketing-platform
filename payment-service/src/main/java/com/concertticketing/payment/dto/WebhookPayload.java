package com.concertticketing.payment.dto;

import static com.concertticketing.common.util.Require.notBlank;

import com.concertticketing.payment.provider.ProviderStatus;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;

/** Sağlayıcı webhook gövdesi (HMAC doğrulandıktan sonra ayrıştırılır). */
@Getter
@JsonIgnoreProperties(ignoreUnknown = true)
public class WebhookPayload {

    private final String eventId;
    private final String providerRef;
    private final String idempotencyKey;
    private final ProviderStatus status;
    private final Integer amountCents;

    @JsonCreator
    public WebhookPayload(@JsonProperty("eventId") String eventId,
                          @JsonProperty("providerRef") String providerRef,
                          @JsonProperty("idempotencyKey") String idempotencyKey,
                          @JsonProperty("status") ProviderStatus status,
                          @JsonProperty("amountCents") Integer amountCents) {
        this.eventId = notBlank(eventId, "eventId");
        this.providerRef = notBlank(providerRef, "providerRef");
        this.idempotencyKey = notBlank(idempotencyKey, "idempotencyKey");
        if (status == null || status == ProviderStatus.UNKNOWN) {
            throw new IllegalArgumentException("status must be SUCCEEDED or FAILED");
        }
        this.status = status;
        this.amountCents = amountCents;
    }
}
