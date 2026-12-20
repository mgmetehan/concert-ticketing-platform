package com.concertticketing.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.payment.config.PaymentProperties;
import com.concertticketing.payment.dto.MockPaymentConfigRequest;
import com.concertticketing.payment.provider.PaymentProviderClient;
import com.concertticketing.payment.repository.PaymentEventRepository;
import com.concertticketing.payment.repository.PaymentRepository;
import com.concertticketing.payment.service.PaymentReconciliationService;
import com.concertticketing.payment.service.PaymentReconciliationServiceImpl;
import com.concertticketing.payment.service.PaymentResultService;
import com.concertticketing.payment.support.AbstractPaymentIT;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class ReconciliationIT extends AbstractPaymentIT {

    static final AtomicLong ORDER_IDS = new AtomicLong(9000);

    @Autowired
    PaymentReconciliationService reconciliation;
    @Autowired
    PaymentRepository paymentRepository;
    @Autowired
    PaymentEventRepository eventRepository;
    @Autowired
    PaymentResultService resultService;
    @Autowired
    PaymentProviderClient provider;
    @Autowired
    MeterRegistry meters;

    @AfterEach
    void restoreMock() {
        mock.update(new MockPaymentConfigRequest(null, 0.0, 0.0, null, null, null, 0.0));
    }

    private long startPayment() throws Exception {
        long orderId = ORDER_IDS.incrementAndGet();
        post("/orders/" + orderId + "/payments", "X-User-Id", "alice", "Idempotency-Key", UUID.randomUUID().toString());
        return orderId;
    }

    private String status(long orderId) {
        return jdbc.queryForObject("select status from payments where order_id = ?", String.class, orderId);
    }

    private int outbox(String type, long orderId) {
        return jdbc.queryForObject("select count(*) from outbox where event_type = ? and aggregate_id = ?",
                Integer.class, type, String.valueOf(orderId));
    }

    @Test
    void lostWebhookIsRecoveredByReconciliation() throws Exception {
        long orderId = startPayment(); // webhook düşürülür (AbstractPaymentIT: dropWebhookRate=1)
        assertThat(status(orderId)).isEqualTo("PENDING");

        reconciliation.reconcileDue();

        assertThat(status(orderId)).isEqualTo("SUCCEEDED");
        assertThat(outbox("PaymentSucceeded", orderId)).isEqualTo(1);
        reconciliation.reconcileDue(); // SUCCEEDED artık sorgulanmaz
        assertThat(outbox("PaymentSucceeded", orderId)).isEqualTo(1);
    }

    @Test
    void declinedPaymentIsRecoveredAsFailed() throws Exception {
        mock.update(new MockPaymentConfigRequest(null, 1.0, null, null, null, null, null));
        long orderId = startPayment();

        reconciliation.reconcileDue();

        assertThat(status(orderId)).isEqualTo("FAILED");
        assertThat(outbox("PaymentFailed", orderId)).isEqualTo(1);
    }

    @Test
    void timedOutChargeWithoutRefIsResolvedThroughIdempotentRetry() throws Exception {
        mock.update(new MockPaymentConfigRequest(null, null, 1.0, null, null, null, null));
        long orderId = startPayment();
        assertThat(jdbc.queryForObject("select provider_ref from payments where order_id = ?", String.class, orderId))
                .isNull();
        mock.update(new MockPaymentConfigRequest(null, null, 0.0, null, null, null, null));

        reconciliation.reconcileDue();

        assertThat(status(orderId)).isEqualTo("SUCCEEDED");
        assertThat(jdbc.queryForObject("select provider_ref from payments where order_id = ?", String.class, orderId))
                .startsWith("prov_");
        assertThat(mock.stats()).containsEntry("charge.created", 1L);
    }

    @Test
    void persistentlyUnknownPaymentBecomesUnknownAndRaisesMetric() throws Exception {
        mock.update(new MockPaymentConfigRequest(null, null, null, null, null, null, 1.0));
        long orderId = startPayment();
        double before = meters.counter("payments.unknown").count();

        reconciliation.reconcileDue();

        assertThat(status(orderId)).isEqualTo("UNKNOWN");
        assertThat(meters.counter("payments.unknown").count()).isEqualTo(before + 1);
        assertThat(outbox("PaymentFailed", orderId)).isZero(); // UNKNOWN sonuç değildir: koltuk bırakılmaz
        assertThat(outbox("PaymentSucceeded", orderId)).isZero();

        // sonradan gerçek sonuç gelirse UNKNOWN'dan çıkılır
        mock.update(new MockPaymentConfigRequest(null, null, null, null, null, null, 0.0));
        Long id = jdbc.queryForObject("select id from payments where order_id = ?", Long.class, orderId);
        resultService.settle(id, com.concertticketing.payment.provider.ProviderStatus.SUCCEEDED);
        assertThat(status(orderId)).isEqualTo("SUCCEEDED");
    }

    @Test
    void youngPaymentStaysPendingWhileIntervalsAndThresholdHaveNotElapsed() throws Exception {
        mock.update(new MockPaymentConfigRequest(null, null, null, null, null, null, 1.0));
        long orderId = startPayment();
        PaymentReconciliationServiceImpl strict = new PaymentReconciliationServiceImpl(paymentRepository,
                eventRepository, resultService, provider, new PaymentProperties(), Clock.systemUTC(),
                new SimpleMeterRegistry(), new com.concertticketing.payment.config.ProviderCallMetrics(
                        new SimpleMeterRegistry()));

        assertThat(strict.reconcileDue()).isZero(); // ilk kontrol 60 sn sonra
        // anında kontrol edilse bile sağlayıcı belirsizse 30 dk dolmadan UNKNOWN olmaz
        strict.checkOrder(orderId);

        assertThat(status(orderId)).isEqualTo("PENDING");
    }

    @Test
    void checkEndpointResolvesPendingPaymentForOrder() throws Exception {
        long orderId = startPayment();

        HttpResponse<String> res = post("/internal/payments/by-order/" + orderId + "/check", "X-Internal-Token",
                INTERNAL_TOKEN);

        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(status(orderId)).isEqualTo("SUCCEEDED");
        assertThat(post("/internal/payments/by-order/" + orderId + "/check", "X-Internal-Token", INTERNAL_TOKEN)
                .statusCode()).isEqualTo(404); // artık PENDING ödeme yok
        assertThat(post("/internal/payments/by-order/" + orderId + "/check").statusCode()).isEqualTo(401);
    }
}
