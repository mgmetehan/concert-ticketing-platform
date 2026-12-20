package com.concertticketing.payment.service;

import com.concertticketing.payment.dto.PaymentDto;

public interface PaymentService {

    /**
     * Çift tıklamaya dayanıklı ödeme başlangıcı. Aynı key ya da aynı order için aktif ödeme varsa mevcut kayıt döner
     * (yeni tahsilat yapılmaz). Sağlayıcı timeout verirse ödeme PENDING kalır.
     */
    PaymentDto initiate(Long orderId, String userId, String idempotencyKey);
}
