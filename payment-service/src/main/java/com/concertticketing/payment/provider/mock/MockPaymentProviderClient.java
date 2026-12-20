package com.concertticketing.payment.provider.mock;

import com.concertticketing.payment.dto.MockPaymentConfigRequest;
import com.concertticketing.payment.provider.ChargeResult;
import com.concertticketing.payment.provider.PaymentProviderClient;
import com.concertticketing.payment.provider.PaymentProviderTimeoutException;
import com.concertticketing.payment.provider.ProviderStatus;
import com.concertticketing.payment.webhook.WebhookSignature;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Gerçek sağlayıcı gibi davranan bellek içi mock: aynı idempotencyKey aynı ödemeyi döner, timeout olsa bile ödeme
 * sağlayıcıda gerçekleşir, webhook gecikebilir, kaybolabilir veya iki kez gelebilir.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.external.payment.mode", havingValue = "mock", matchIfMissing = true)
@EnableConfigurationProperties(MockPaymentProperties.class)
public class MockPaymentProviderClient implements PaymentProviderClient, MockPaymentControl, DisposableBean {

    private record Payment(String providerRef, String idempotencyKey, int amountCents, ProviderStatus status,
                           boolean refunded) {
    }

    private final Map<String, Payment> byKey = new ConcurrentHashMap<>();
    private final Map<String, Payment> byRef = new ConcurrentHashMap<>();
    private final Map<String, Long> counters = new ConcurrentHashMap<>();
    private final AtomicReference<MockPaymentSettings> settings;
    private final String webhookUrl;
    private final String webhookSecret;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build();
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2, Thread.ofVirtual().factory());

    public MockPaymentProviderClient(MockPaymentProperties properties,
                                     @Value("${app.security.webhook-secret}") String webhookSecret,
                                     @Value("${server.port:8104}") int serverPort) {
        this.settings = new AtomicReference<>(properties.toSettings());
        this.webhookSecret = webhookSecret;
        this.webhookUrl = properties.getWebhookUrl().isBlank()
                ? "http://localhost:" + serverPort + "/webhooks/payments" : properties.getWebhookUrl();
    }

    @Override
    public ChargeResult charge(String idempotencyKey, int amountCents) {
        count("charge.calls");
        MockPaymentSettings s = settings.get();
        sleep(s.getLatencyMs());
        Payment existing = byKey.get(idempotencyKey);
        if (existing != null) {
            return new ChargeResult(existing.providerRef(), existing.status());
        }
        ProviderStatus outcome = roll(s.getFailRate()) ? ProviderStatus.FAILED : ProviderStatus.SUCCEEDED;
        Payment fresh = new Payment("prov_" + UUID.randomUUID(), idempotencyKey, amountCents, outcome, false);
        Payment winner = byKey.putIfAbsent(idempotencyKey, fresh);
        if (winner != null) {
            return new ChargeResult(winner.providerRef(), winner.status());
        }
        byRef.put(fresh.providerRef(), fresh);
        count("charge.created");
        scheduleWebhook(fresh, s);
        if (roll(s.getTimeoutRate())) {
            count("charge.timeouts");
            throw new PaymentProviderTimeoutException("mock provider timeout for " + idempotencyKey);
        }
        return new ChargeResult(fresh.providerRef(), fresh.status());
    }

    @Override
    public ProviderStatus getStatus(String providerRef) {
        count("status.calls");
        Payment p = byRef.get(providerRef);
        if (p == null || roll(settings.get().getStatusUnknownRate())) {
            return ProviderStatus.UNKNOWN;
        }
        return p.status();
    }

    @Override
    public void refund(String providerRef) {
        count("refund.calls");
        byRef.computeIfPresent(providerRef, (k, p) -> new Payment(p.providerRef(), p.idempotencyKey(),
                p.amountCents(), p.status(), true));
    }

    private void scheduleWebhook(Payment p, MockPaymentSettings s) {
        if (roll(s.getDropWebhookRate())) {
            count("webhook.dropped");
            return;
        }
        int copies = roll(s.getDuplicateWebhookRate()) ? 2 : 1;
        for (int i = 0; i < copies; i++) {
            scheduler.schedule(() -> deliverWebhook(p), s.getWebhookDelayMs() + i * 50L, TimeUnit.MILLISECONDS);
        }
    }

    private void deliverWebhook(Payment p) {
        try {
            // eventId providerRef'ten türer: tekrar gönderimler aynı provider_event_id'yi taşır
            String body = mapper.writeValueAsString(Map.of("eventId", "evt_" + p.providerRef(),
                    "providerRef", p.providerRef(), "idempotencyKey", p.idempotencyKey(),
                    "status", p.status().name(), "amountCents", p.amountCents()));
            HttpRequest req = HttpRequest.newBuilder(URI.create(webhookUrl)).timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "application/json")
                    .header(WebhookSignature.HEADER, WebhookSignature.sign(webhookSecret, body))
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build();
            HttpResponse<Void> res = http.send(req, HttpResponse.BodyHandlers.discarding());
            count("webhook.sent");
            if (res.statusCode() >= 400) {
                log.warn("Mock webhook rejected: status={} ref={}", res.statusCode(), p.providerRef());
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Mock webhook delivery failed: ref={} error={}", p.providerRef(), e.toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Override
    public MockPaymentSettings settings() {
        return settings.get();
    }

    @Override
    public MockPaymentSettings update(MockPaymentConfigRequest p) {
        return settings.updateAndGet(c -> c.toBuilder()
                .latencyMs(p.getLatencyMs() != null ? p.getLatencyMs() : c.getLatencyMs())
                .failRate(p.getFailRate() != null ? p.getFailRate() : c.getFailRate())
                .timeoutRate(p.getTimeoutRate() != null ? p.getTimeoutRate() : c.getTimeoutRate())
                .dropWebhookRate(p.getDropWebhookRate() != null ? p.getDropWebhookRate() : c.getDropWebhookRate())
                .duplicateWebhookRate(p.getDuplicateWebhookRate() != null
                        ? p.getDuplicateWebhookRate() : c.getDuplicateWebhookRate())
                .webhookDelayMs(p.getWebhookDelayMs() != null ? p.getWebhookDelayMs() : c.getWebhookDelayMs())
                .statusUnknownRate(p.getStatusUnknownRate() != null
                        ? p.getStatusUnknownRate() : c.getStatusUnknownRate())
                .build());
    }

    @Override
    public Map<String, Long> stats() {
        return new TreeMap<>(counters);
    }

    @Override
    public void reset() {
        byKey.clear();
        byRef.clear();
        counters.clear();
    }

    @Override
    public void destroy() {
        scheduler.shutdownNow();
    }

    private void count(String name) {
        counters.merge(name, 1L, Long::sum);
    }

    private static boolean roll(double rate) {
        return rate > 0 && ThreadLocalRandom.current().nextDouble() < rate;
    }

    private static void sleep(long ms) {
        if (ms <= 0) {
            return;
        }
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
