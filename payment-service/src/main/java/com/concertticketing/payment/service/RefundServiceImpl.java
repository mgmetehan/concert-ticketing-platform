package com.concertticketing.payment.service;

import com.concertticketing.payment.config.ProviderCallMetrics;
import com.concertticketing.payment.entity.PaymentStatus;
import com.concertticketing.payment.provider.PaymentProviderClient;
import com.concertticketing.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class RefundServiceImpl implements RefundService {

    private final ProviderCallMetrics metrics;
    private final PaymentRepository paymentRepository;
    private final PaymentProviderClient provider;

    @Override
    public void refundOrder(Long orderId) {
        paymentRepository.findFirstByOrderIdAndStatus(orderId, PaymentStatus.SUCCEEDED).ifPresentOrElse(payment -> {
            // sağlayıcı çağrısı transaction dışında; hata fırlarsa mesaj yeniden denenir (iade idempotent)
            metrics.time("refund", () -> {
                provider.refund(payment.getProviderRef());
                return null;
            });
            paymentRepository.transition(payment.getId(), PaymentStatus.SUCCEEDED.name(),
                    PaymentStatus.REFUNDED.name());
        }, () -> log.info("No SUCCEEDED payment to refund for order {}", orderId));
    }
}
