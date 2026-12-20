package com.concertticketing.booking.service;

import com.concertticketing.booking.dto.PaymentStartDto;

public interface PaymentTransitionService {

    /**
     * HELD → PAYMENT_PENDING (idempotent: zaten PAYMENT_PENDING ise aynı sonucu döner). Süresi dolmuşsa GoneException,
     * PAID/CANCELLED ise ConflictException, başkasının order'ı için NotFoundException.
     */
    PaymentStartDto beginPayment(long orderId, String userId);
}
