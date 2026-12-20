package com.concertticketing.booking.dto;

import lombok.Getter;

/** Hold sonucu: yeni order mı yoksa aynı Idempotency-Key ile tekrar mı (HTTP 201 / 200). */
@Getter
public class HoldOutcomeDto {

    private final OrderDto order;
    private final boolean created;

    public HoldOutcomeDto(OrderDto order, boolean created) {
        this.order = order;
        this.created = created;
    }
}
