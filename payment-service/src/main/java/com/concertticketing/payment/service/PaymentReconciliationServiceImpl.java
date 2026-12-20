package com.concertticketing.payment.service;

import com.concertticketing.common.exception.NotFoundException;
import com.concertticketing.payment.config.ProviderCallMetrics;
import com.concertticketing.payment.config.PaymentProperties;
import com.concertticketing.payment.dto.PaymentDto;
import com.concertticketing.payment.entity.Payment;
import com.concertticketing.payment.entity.PaymentStatus;
import com.concertticketing.payment.provider.ChargeResult;
import com.concertticketing.payment.provider.PaymentProviderClient;
import com.concertticketing.payment.provider.PaymentProviderTimeoutException;
import com.concertticketing.payment.provider.ProviderStatus;
import com.concertticketing.payment.repository.PaymentEventRepository;
import com.concertticketing.payment.repository.PaymentRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Callback kaybolsa bile gerçeğe ulaşır. Bilinçli olarak @Transactional değil: sağlayıcı çağrısı transaction dışında,
 * sonuç {@link PaymentResultService#settle} içinde (CAS + outbox, tek transaction) uygulanır.
 */
@Slf4j
@Service
public class PaymentReconciliationServiceImpl implements PaymentReconciliationService {

    private final ProviderCallMetrics metrics;
    private final PaymentRepository paymentRepository;
    private final PaymentEventRepository eventRepository;
    private final PaymentResultService resultService;
    private final PaymentProviderClient provider;
    private final PaymentProperties properties;
    private final Clock clock;
    private final Counter unknownCounter;

    public PaymentReconciliationServiceImpl(PaymentRepository paymentRepository,
                                            PaymentEventRepository eventRepository,
                                            PaymentResultService resultService, PaymentProviderClient provider,
                                            PaymentProperties properties, Clock clock, MeterRegistry meters,
                                            ProviderCallMetrics metrics) {
        this.metrics = metrics;
        this.paymentRepository = paymentRepository;
        this.eventRepository = eventRepository;
        this.resultService = resultService;
        this.provider = provider;
        this.properties = properties;
        this.clock = clock;
        this.unknownCounter = Counter.builder("payments.unknown")
                .description("Reconciliation sonrası belirsiz kalan (UNKNOWN) ödemeler").register(meters);
    }

    @Override
    public int reconcileDue() {
        List<Integer> gaps = properties.getReconcile().getIntervalsSeconds();
        List<Payment> due = paymentRepository.findDueForReconciliation(gap(gaps, 0), gap(gaps, 1), gap(gaps, 2),
                properties.getReconcile().getBatchSize());
        due.forEach(this::check);
        return due.size();
    }

    @Override
    public PaymentDto checkOrder(Long orderId) {
        Payment payment = paymentRepository.findFirstByOrderIdAndStatus(orderId, PaymentStatus.PENDING)
                .orElseThrow(() -> new NotFoundException("No pending payment for order " + orderId));
        check(payment);
        return new PaymentDto(paymentRepository.findById(payment.getId()).orElseThrow());
    }

    private void check(Payment payment) {
        ProviderStatus status = query(payment);
        eventRepository.recordCheck(payment.getId());
        if (status != ProviderStatus.UNKNOWN) {
            resultService.settle(payment.getId(), status);
            return;
        }
        Duration age = Duration.between(payment.getCreatedAt(), clock.instant());
        if (age.compareTo(Duration.ofMinutes(properties.getUnknownAfterMinutes())) >= 0
                && paymentRepository.transition(payment.getId(), PaymentStatus.PENDING.name(),
                PaymentStatus.UNKNOWN.name()) == 1) {
            // para çekilmiş olabilir: koltuk bırakılmaz, manuel inceleme
            unknownCounter.increment();
            log.warn("Payment {} (order {}) is UNKNOWN after {} min, manual review needed", payment.getId(),
                    payment.getOrderId(), age.toMinutes());
        }
    }

    /** Sağlayıcıdan sonucu öğrenir; timeout ve belirsizlik UNKNOWN sayılır, başarısızlık sayılmaz. */
    private ProviderStatus query(Payment payment) {
        try {
            if (payment.getProviderRef() != null) {
                return metrics.time("status", () -> provider.getStatus(payment.getProviderRef()));
            }
            // charge timeout'a düştü ve webhook gelmedi: aynı key ile tekrar çağrı yeni ödeme yaratmaz, ref'i verir
            ChargeResult result = metrics.time("charge",
                    () -> provider.charge(payment.getIdempotencyKey(), payment.getAmountCents()));
            paymentRepository.setProviderRef(payment.getId(), result.getProviderRef());
            return result.getStatus();
        } catch (PaymentProviderTimeoutException e) {
            return ProviderStatus.UNKNOWN;
        }
    }

    private static int gap(List<Integer> gaps, int index) {
        return gaps.get(Math.min(index, gaps.size() - 1));
    }
}
