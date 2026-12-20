package com.concertticketing.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.payment.service.RefundService;
import com.concertticketing.payment.support.AbstractPaymentIT;
import com.concertticketing.payment.webhook.WebhookSignature;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class WebhookIT extends AbstractPaymentIT {

    static final String SECRET = "test-webhook-secret";
    static final AtomicLong ORDER_IDS = new AtomicLong(5000);

    @Autowired
    RefundService refundService;

    /** Ödeme başlatır ve idempotency key'ini döner. */
    private String startPayment(long orderId) throws Exception {
        String key = UUID.randomUUID().toString();
        assertThat(post("/orders/" + orderId + "/payments", "X-User-Id", "alice", "Idempotency-Key", key)
                .statusCode()).isEqualTo(202);
        return key;
    }

    private String body(String eventId, String key, String status) {
        String ref = jdbc.queryForObject("select provider_ref from payments where idempotency_key = ?", String.class,
                key);
        return "{\"eventId\":\"" + eventId + "\",\"providerRef\":\"" + ref + "\",\"idempotencyKey\":\"" + key
                + "\",\"status\":\"" + status + "\",\"amountCents\":10000}";
    }

    private HttpResponse<String> webhook(String body, String signature) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/webhooks/payments"))
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (signature != null) {
            b.header(WebhookSignature.HEADER, signature);
        }
        return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> signed(String body) throws Exception {
        return webhook(body, WebhookSignature.sign(SECRET, body));
    }

    private String status(String key) {
        return jdbc.queryForObject("select status from payments where idempotency_key = ?", String.class, key);
    }

    private int outbox(String type, long orderId) {
        return jdbc.queryForObject("select count(*) from outbox where event_type = ? and aggregate_id = ?",
                Integer.class, type, String.valueOf(orderId));
    }

    @Test
    void successWebhookSettlesOnceEvenWhenDeliveredTwice() throws Exception {
        long orderId = ORDER_IDS.incrementAndGet();
        String key = startPayment(orderId);
        String body = body("evt-" + key, key, "SUCCEEDED");

        assertThat(signed(body).body()).contains("processed");
        assertThat(signed(body).body()).contains("duplicate");

        assertThat(status(key)).isEqualTo("SUCCEEDED");
        assertThat(outbox("PaymentSucceeded", orderId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from payment_events where provider_event_id = ?",
                Integer.class, "evt-" + key)).isEqualTo(1);
    }

    @Test
    void invalidOrMissingSignatureIs401AndChangesNothing() throws Exception {
        long orderId = ORDER_IDS.incrementAndGet();
        String key = startPayment(orderId);
        String body = body("evt-" + key, key, "SUCCEEDED");

        assertThat(webhook(body, "deadbeef").statusCode()).isEqualTo(401);
        assertThat(webhook(body, null).statusCode()).isEqualTo(401);
        assertThat(webhook(body + " ", WebhookSignature.sign(SECRET, body)).statusCode()).isEqualTo(401);

        assertThat(status(key)).isEqualTo("PENDING");
        assertThat(outbox("PaymentSucceeded", orderId)).isZero();
    }

    @Test
    void failedWebhookMarksFailedAndEmitsPaymentFailed() throws Exception {
        long orderId = ORDER_IDS.incrementAndGet();
        String key = startPayment(orderId);

        assertThat(signed(body("evt-f-" + key, key, "FAILED")).statusCode()).isEqualTo(200);

        assertThat(status(key)).isEqualTo("FAILED");
        assertThat(outbox("PaymentFailed", orderId)).isEqualTo(1);
        // sonuçlanmış ödemeye gelen farklı olay durumu geri çevirmez
        assertThat(signed(body("evt-s-" + key, key, "SUCCEEDED")).statusCode()).isEqualTo(200);
        assertThat(status(key)).isEqualTo("FAILED");
        assertThat(outbox("PaymentSucceeded", orderId)).isZero();
    }

    @Test
    void malformedSignedBodyIs422() throws Exception {
        String body = "{\"eventId\":\"x\"}";
        assertThat(signed(body).statusCode()).isEqualTo(422);
    }

    @Test
    void refundIsIdempotentAndMarksRefunded() throws Exception {
        long orderId = ORDER_IDS.incrementAndGet();
        String key = startPayment(orderId);
        signed(body("evt-r-" + key, key, "SUCCEEDED"));

        refundService.refundOrder(orderId);
        refundService.refundOrder(orderId);

        assertThat(status(key)).isEqualTo("REFUNDED");
        assertThat(mock.stats()).containsEntry("refund.calls", 1L);
    }
}
