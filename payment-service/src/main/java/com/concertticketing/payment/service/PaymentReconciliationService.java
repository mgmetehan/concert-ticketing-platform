package com.concertticketing.payment.service;

import com.concertticketing.payment.dto.PaymentDto;

public interface PaymentReconciliationService {

    /** Kontrol zamanı gelen PENDING ödemeleri sağlayıcıya sorar. @return kontrol edilen ödeme sayısı */
    int reconcileDue();

    /** Order'ın PENDING ödemesini hemen sorgular (kullanıcı polling'i tetikler). Ödeme yoksa NotFoundException. */
    PaymentDto checkOrder(Long orderId);
}
