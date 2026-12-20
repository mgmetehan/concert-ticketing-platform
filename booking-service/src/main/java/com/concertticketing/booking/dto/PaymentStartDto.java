package com.concertticketing.booking.dto;

import com.concertticketing.booking.entity.Order;
import com.concertticketing.booking.entity.OrderStatus;
import lombok.Getter;

/** begin-payment yanıtı: ödeme servisinin tahsilat için ihtiyaç duyduğu alanlar. */
@Getter
public class PaymentStartDto {

    private final Long orderId;
    private final String userId;
    private final int totalCents;
    private final OrderStatus status;

    public PaymentStartDto(Order order) {
        this.orderId = order.getId();
        this.userId = order.getUserId();
        this.totalCents = order.getTotalCents();
        this.status = order.getStatus();
    }
}
