package com.concertticketing.payment.provider.mock;

import lombok.Builder;
import lombok.Getter;

/** Mock davranış ayarları (değişmez; güncelleme yeni örnek üretir). Oranlar 0..1. */
@Getter
@Builder(toBuilder = true)
public class MockPaymentSettings {

    private final long latencyMs;
    private final double failRate;
    private final double timeoutRate;
    private final double dropWebhookRate;
    private final double duplicateWebhookRate;
    private final long webhookDelayMs;
    /** getStatus çağrısının sağlayıcı tarafında belirsiz (UNKNOWN) dönme oranı. */
    private final double statusUnknownRate;
}
