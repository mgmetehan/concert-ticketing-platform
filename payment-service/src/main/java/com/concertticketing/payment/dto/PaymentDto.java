package com.concertticketing.payment.dto;

import com.concertticketing.payment.entity.Payment;
import com.concertticketing.payment.entity.PaymentStatus;
import lombok.Getter;

@Getter
public class PaymentDto {

    private final Long paymentId;
    private final Long orderId;
    private final PaymentStatus status;
    private final Integer amountCents;

    public PaymentDto(Payment payment) {
        this.paymentId = payment.getId();
        this.orderId = payment.getOrderId();
        this.status = payment.getStatus();
        this.amountCents = payment.getAmountCents();
    }
}
