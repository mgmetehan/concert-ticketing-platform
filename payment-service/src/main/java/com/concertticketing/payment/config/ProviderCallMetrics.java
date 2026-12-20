package com.concertticketing.payment.config;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/** Ödeme sağlayıcısına giden her çağrının süresi ({@code payment_provider_call_seconds{op,outcome}}). */
@Component
public class ProviderCallMetrics {

    private final MeterRegistry registry;

    public ProviderCallMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    /** Çağrıyı ölçer; exception (ör. timeout) {@code outcome=error} olarak sayılır ve aynen yeniden fırlatılır. */
    public <T> T time(String op, Supplier<T> call) {
        Timer.Sample sample = Timer.start(registry);
        String outcome = "ok";
        try {
            return call.get();
        } catch (RuntimeException e) {
            outcome = "error";
            throw e;
        } finally {
            sample.stop(Timer.builder("payment.provider.call").tag("op", op).tag("outcome", outcome)
                    .publishPercentileHistogram().register(registry));
        }
    }
}
