package com.concertticketing.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.payment.dto.MockPaymentConfigRequest;
import com.concertticketing.payment.support.AbstractPaymentIT;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class PaymentInitiationIT extends AbstractPaymentIT {

    static final AtomicLong ORDER_IDS = new AtomicLong(1000);

    private HttpResponse<String> pay(long orderId, String key, String user) throws Exception {
        return post("/orders/" + orderId + "/payments", "X-User-Id", user, "Idempotency-Key", key);
    }

    private long calls() {
        return mock.stats().getOrDefault("charge.calls", 0L);
    }

    private String statusOf(long orderId) {
        return jdbc.queryForObject("select string_agg(status, ',') from payments where order_id = ?", String.class,
                orderId);
    }

    @Test
    void sameKeyTwiceCallsProviderOnce() throws Exception {
        long orderId = ORDER_IDS.incrementAndGet();
        String key = UUID.randomUUID().toString();

        HttpResponse<String> first = pay(orderId, key, "alice");
        HttpResponse<String> second = pay(orderId, key, "alice");

        assertThat(first.statusCode()).isEqualTo(202);
        assertThat(second.statusCode()).isEqualTo(202);
        assertThat(first.body()).contains("\"status\":\"PENDING\"").contains("\"amountCents\":10000");
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(calls()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from payments where order_id = ?", Integer.class, orderId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("select provider_ref from payments where order_id = ?", String.class, orderId))
                .startsWith("prov_");
        assertThat(get("/internal/mock/payment/stats", "X-Internal-Token", INTERNAL_TOKEN).body())
                .contains("\"charge.calls\":1");
    }

    @Test
    void differentKeyForSameOrderReturnsExistingPayment() throws Exception {
        long orderId = ORDER_IDS.incrementAndGet();

        HttpResponse<String> first = pay(orderId, UUID.randomUUID().toString(), "alice");
        HttpResponse<String> second = pay(orderId, UUID.randomUUID().toString(), "alice");

        assertThat(second.statusCode()).isEqualTo(202);
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(calls()).isEqualTo(1);
        assertThat(statusOf(orderId)).isEqualTo("PENDING");
    }

    @Test
    void expiredOrderGets410AndProviderIsNeverCalled() throws Exception {
        long orderId = ORDER_IDS.incrementAndGet();
        BOOKING.respondWith(orderId, 410);

        HttpResponse<String> res = pay(orderId, UUID.randomUUID().toString(), "alice");

        assertThat(res.statusCode()).isEqualTo(410);
        assertThat(calls()).isZero();
        assertThat(statusOf(orderId)).isEqualTo("FAILED");

        // ödeme kaydı serbest: sipariş düzelirse yeni key ile tekrar denenebilir
        BOOKING.respondWith(orderId, 200);
        assertThat(pay(orderId, UUID.randomUUID().toString(), "alice").statusCode()).isEqualTo(202);
    }

    @Test
    void providerTimeoutLeavesPaymentPendingWithoutSecondCharge() throws Exception {
        mock.update(new MockPaymentConfigRequest(null, null, 1.0, null, null, null, null));
        long orderId = ORDER_IDS.incrementAndGet();
        String key = UUID.randomUUID().toString();

        HttpResponse<String> res = pay(orderId, key, "alice");
        pay(orderId, UUID.randomUUID().toString(), "alice");

        assertThat(res.statusCode()).isEqualTo(202);
        assertThat(res.body()).contains("\"status\":\"PENDING\"");
        assertThat(statusOf(orderId)).isEqualTo("PENDING");
        assertThat(calls()).isEqualTo(1);
        mock.update(new MockPaymentConfigRequest(null, null, 0.0, null, null, null, null));
    }

    @Test
    void foreignUserAndReusedKeyAreConflicts() throws Exception {
        long orderId = ORDER_IDS.incrementAndGet();
        String key = UUID.randomUUID().toString();
        pay(orderId, key, "alice");

        assertThat(pay(orderId, UUID.randomUUID().toString(), "mallory").statusCode()).isEqualTo(409);
        assertThat(pay(ORDER_IDS.incrementAndGet(), key, "alice").statusCode()).isEqualTo(409);
    }

    @Test
    void missingHeadersAreRejectedAndInternalEndpointsNeedToken() throws Exception {
        long orderId = ORDER_IDS.incrementAndGet();

        assertThat(post("/orders/" + orderId + "/payments", "X-User-Id", "alice").statusCode()).isEqualTo(422);
        assertThat(post("/orders/" + orderId + "/payments", "Idempotency-Key", "k").statusCode()).isEqualTo(401);
        assertThat(get("/internal/mock/payment/stats").statusCode()).isEqualTo(401);
    }
}
