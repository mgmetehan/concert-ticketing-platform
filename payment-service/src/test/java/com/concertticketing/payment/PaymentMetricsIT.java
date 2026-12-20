package com.concertticketing.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.concertticketing.payment.config.ProviderCallMetrics;
import com.concertticketing.payment.support.AbstractPaymentIT;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class PaymentMetricsIT extends AbstractPaymentIT {

    @Autowired
    MeterRegistry meters;

    /** PostgreSQL test sınıfları arasında paylaşılır: bırakılan satır reconciliation testlerini etkilemesin. */
    @AfterEach
    void cleanUp() {
        jdbc.update("delete from payments where idempotency_key like 'metrics-%'");
    }

    @Test
    void pendingOlderThanFiveMinutesGaugeCountsOnlyStalePayments() {
        double before = meters.get("payments.pending.older.than.5m").gauge().value();
        jdbc.update("insert into payments (order_id, user_id, amount_cents, status, idempotency_key, created_at) "
                + "values (9001, 'u', 100, 'INITIATED', 'metrics-old', now() - interval '10 minutes')");
        jdbc.update("insert into payments (order_id, user_id, amount_cents, status, idempotency_key) "
                + "values (9002, 'u', 100, 'INITIATED', 'metrics-fresh')");

        assertThat(meters.get("payments.pending.older.than.5m").gauge().value() - before).isEqualTo(1);
    }

    @Test
    void providerCallTimerSeparatesOutcomes() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ProviderCallMetrics metrics = new ProviderCallMetrics(registry);

        assertThat(metrics.time("charge", () -> "ok")).isEqualTo("ok");
        assertThatThrownBy(() -> metrics.time("charge", () -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(registry.get("payment.provider.call").tag("op", "charge").tag("outcome", "ok").timer().count())
                .isEqualTo(1);
        assertThat(registry.get("payment.provider.call").tag("op", "charge").tag("outcome", "error").timer().count())
                .isEqualTo(1);
    }
}
