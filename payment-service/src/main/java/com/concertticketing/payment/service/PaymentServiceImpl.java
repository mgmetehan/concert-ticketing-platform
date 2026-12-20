package com.concertticketing.payment.service;

import com.concertticketing.common.exception.ConflictException;
import com.concertticketing.common.exception.UnauthorizedException;
import com.concertticketing.common.exception.ValidationException;
import com.concertticketing.payment.config.ProviderCallMetrics;
import com.concertticketing.payment.client.BookingClient;
import com.concertticketing.payment.dto.BeginPaymentRequest;
import com.concertticketing.payment.dto.PaymentDto;
import com.concertticketing.payment.dto.PaymentStartResponse;
import com.concertticketing.payment.entity.Payment;
import com.concertticketing.payment.entity.PaymentStatus;
import com.concertticketing.payment.provider.ChargeResult;
import com.concertticketing.payment.provider.PaymentProviderClient;
import com.concertticketing.payment.provider.PaymentProviderTimeoutException;
import com.concertticketing.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Bilinçli olarak @Transactional değil: Feign ve sağlayıcı çağrıları transaction dışında kalır, her yazma
 * repository'nin kısa CAS/insert transaction'ıdır.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentServiceImpl implements PaymentService {

    private static final int MAX_KEY_LENGTH = 100;

    private final ProviderCallMetrics metrics;
    private final PaymentRepository paymentRepository;
    private final BookingClient bookingClient;
    private final PaymentProviderClient provider;

    @Override
    public PaymentDto initiate(Long orderId, String userId, String idempotencyKey) {
        validate(userId, idempotencyKey);
        if (paymentRepository.insertIfAbsent(orderId, userId, idempotencyKey) == 0) {
            return new PaymentDto(existing(orderId, userId, idempotencyKey));
        }
        Payment payment = paymentRepository.findByIdempotencyKey(idempotencyKey).orElseThrow();
        PaymentStartResponse start = beginPayment(payment, userId);
        paymentRepository.markPending(payment.getId(), start.getTotalCents());
        charge(payment.getId(), idempotencyKey, start.getTotalCents());
        return new PaymentDto(paymentRepository.findById(payment.getId()).orElseThrow());
    }

    private PaymentStartResponse beginPayment(Payment payment, String userId) {
        try {
            return bookingClient.beginPayment(payment.getOrderId(), new BeginPaymentRequest(userId)).getData();
        } catch (RuntimeException e) {
            // tahsilat hiç denenmedi: ödeme kaydı serbest bırakılır, kullanıcı yeni key ile tekrar deneyebilir
            paymentRepository.transition(payment.getId(), PaymentStatus.INITIATED.name(), PaymentStatus.FAILED.name());
            throw e;
        }
    }

    private void charge(Long paymentId, String idempotencyKey, int amountCents) {
        try {
            ChargeResult result = metrics.time("charge", () -> provider.charge(idempotencyKey, amountCents));
            paymentRepository.setProviderRef(paymentId, result.getProviderRef());
        } catch (PaymentProviderTimeoutException e) {
            // timeout başarısızlık değildir: ödeme PENDING kalır, sonucu webhook veya reconciliation getirir
            log.warn("Payment {} charge timed out, left PENDING", paymentId);
        }
    }

    private Payment existing(Long orderId, String userId, String idempotencyKey) {
        Payment byKey = paymentRepository.findByIdempotencyKey(idempotencyKey).orElse(null);
        if (byKey != null) {
            if (!byKey.getOrderId().equals(orderId) || !byKey.getUserId().equals(userId)) {
                throw new ConflictException("Idempotency-Key already used for another request");
            }
            return byKey;
        }
        // farklı key ile aynı order: aktif ödeme neyse o döner
        Payment active = paymentRepository.findActiveByOrderId(orderId)
                .orElseThrow(() -> new ConflictException("Payment could not be created, retry"));
        if (!active.getUserId().equals(userId)) {
            throw new ConflictException("Order already has an active payment");
        }
        return active;
    }

    private static void validate(String userId, String idempotencyKey) {
        if (userId == null || userId.isBlank()) {
            throw new UnauthorizedException("Missing user");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > MAX_KEY_LENGTH) {
            throw new ValidationException("Idempotency-Key header is required (max " + MAX_KEY_LENGTH + " chars)");
        }
    }
}
