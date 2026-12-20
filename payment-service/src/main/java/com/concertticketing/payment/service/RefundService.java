package com.concertticketing.payment.service;

public interface RefundService {

    /** Order için SUCCEEDED ödemeyi sağlayıcıda iade eder ve REFUNDED yapar. Ödeme yoksa ya da zaten iade edildiyse no-op. */
    void refundOrder(Long orderId);
}
