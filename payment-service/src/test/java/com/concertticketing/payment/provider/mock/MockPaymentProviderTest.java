package com.concertticketing.payment.provider.mock;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.concertticketing.payment.dto.MockPaymentConfigRequest;
import com.concertticketing.payment.provider.ChargeResult;
import com.concertticketing.payment.provider.PaymentProviderTimeoutException;
import com.concertticketing.payment.provider.ProviderStatus;
import com.concertticketing.payment.webhook.WebhookSignature;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MockPaymentProviderTest {

    static final String SECRET = "test-secret";

    HttpServer receiver;
    final List<String> bodies = new CopyOnWriteArrayList<>();
    final List<Boolean> validSignatures = new CopyOnWriteArrayList<>();
    MockPaymentProviderClient provider;

    @BeforeEach
    void start() throws IOException {
        receiver = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        receiver.createContext("/webhooks/payments", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            bodies.add(body);
            validSignatures.add(WebhookSignature.verify(SECRET, body,
                    ex.getRequestHeaders().getFirst(WebhookSignature.HEADER)));
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        receiver.start();
        MockPaymentProperties props = new MockPaymentProperties();
        props.setWebhookDelayMs(20);
        props.setWebhookUrl("http://127.0.0.1:" + receiver.getAddress().getPort() + "/webhooks/payments");
        provider = new MockPaymentProviderClient(props, SECRET, 0);
    }

    @AfterEach
    void stop() {
        provider.destroy();
        receiver.stop(0);
    }

    private void configure(Double drop, Double duplicate, Double timeout) {
        provider.update(new MockPaymentConfigRequest(null, null, timeout, drop, duplicate, null, null));
    }

    @Test
    void sameIdempotencyKeyDoesNotCreateSecondPayment() {
        ChargeResult first = provider.charge("k1", 5000);
        ChargeResult second = provider.charge("k1", 5000);

        assertThat(second.getProviderRef()).isEqualTo(first.getProviderRef());
        assertThat(provider.stats()).containsEntry("charge.calls", 2L).containsEntry("charge.created", 1L);
        assertThat(provider.charge("k2", 5000).getProviderRef()).isNotEqualTo(first.getProviderRef());
    }

    @Test
    void webhookIsSignedAndSentOnce() {
        provider.charge("k1", 5000);

        await().atMost(Duration.ofSeconds(3)).until(() -> bodies.size() == 1);
        assertThat(validSignatures).containsExactly(true);
        assertThat(bodies.get(0)).contains("\"status\":\"SUCCEEDED\"");
    }

    @Test
    void droppedWebhookNeverArrivesButStatusIsQueryable() throws Exception {
        configure(1.0, null, null);
        ChargeResult r = provider.charge("k1", 5000);

        Thread.sleep(300);
        assertThat(bodies).isEmpty();
        assertThat(provider.getStatus(r.getProviderRef())).isEqualTo(ProviderStatus.SUCCEEDED);
        assertThat(provider.stats()).containsEntry("webhook.dropped", 1L);
    }

    @Test
    void duplicateWebhookIsDeliveredTwiceWithSameEventId() {
        configure(null, 1.0, null);
        provider.charge("k1", 5000);

        await().atMost(Duration.ofSeconds(3)).until(() -> bodies.size() == 2);
        assertThat(bodies.get(0)).isEqualTo(bodies.get(1));
    }

    @Test
    void timeoutStillCompletesPaymentAtProvider() {
        configure(null, null, 1.0);

        assertThatThrownBy(() -> provider.charge("k1", 5000)).isInstanceOf(PaymentProviderTimeoutException.class);

        await().atMost(Duration.ofSeconds(3)).until(() -> bodies.size() == 1);
        String ref = bodies.get(0).replaceAll(".*\"providerRef\":\"([^\"]+)\".*", "$1");
        assertThat(provider.getStatus(ref)).isEqualTo(ProviderStatus.SUCCEEDED);
        // timeout sonrası aynı key ile tekrar sorgu yeni ödeme yaratmaz
        assertThat(provider.charge("k1", 5000).getProviderRef()).isEqualTo(ref);
    }

    @Test
    void failRateDeclinesAndUnknownRefIsUnknown() {
        provider.update(new MockPaymentConfigRequest(null, 1.0, null, null, null, null, null));

        assertThat(provider.charge("k1", 5000).getStatus()).isEqualTo(ProviderStatus.FAILED);
        assertThat(provider.getStatus("nope")).isEqualTo(ProviderStatus.UNKNOWN);
    }
}
