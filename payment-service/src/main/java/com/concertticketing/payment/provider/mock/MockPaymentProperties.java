package com.concertticketing.payment.provider.mock;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code app.mock.payment.*} başlangıç değerleri. */
@Getter
@Setter
@ConfigurationProperties("app.mock.payment")
public class MockPaymentProperties {

    private long latencyMs = 0;
    private double failRate = 0;
    private double timeoutRate = 0;
    private double dropWebhookRate = 0;
    private double duplicateWebhookRate = 0;
    private long webhookDelayMs = 500;
    private double statusUnknownRate = 0;
    /** Boşsa http://localhost:{server.port}/webhooks/payments */
    private String webhookUrl = "";

    public MockPaymentSettings toSettings() {
        return MockPaymentSettings.builder().latencyMs(latencyMs).failRate(failRate).timeoutRate(timeoutRate)
                .dropWebhookRate(dropWebhookRate).duplicateWebhookRate(duplicateWebhookRate)
                .webhookDelayMs(webhookDelayMs).statusUnknownRate(statusUnknownRate).build();
    }
}
