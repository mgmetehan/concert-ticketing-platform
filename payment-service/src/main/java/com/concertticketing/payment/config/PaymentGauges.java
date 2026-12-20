package com.concertticketing.payment.config;

import com.concertticketing.payment.repository.PaymentRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/** Para çekilmiş olabilecek ama 5 dk'dır sonuçlanmamış ödemeler (zayıf nokta: belirsiz ödeme birikimi). */
@Component
public class PaymentGauges {

    public PaymentGauges(MeterRegistry registry, PaymentRepository payments) {
        Gauge.builder("payments.pending.older.than.5m", payments, PaymentRepository::countPendingOlderThanFiveMinutes)
                .description("INITIATED/PENDING durumunda 5 dakikadan eski ödeme sayısı").register(registry);
    }
}
