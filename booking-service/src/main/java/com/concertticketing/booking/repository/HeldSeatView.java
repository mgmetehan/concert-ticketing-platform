package com.concertticketing.booking.repository;

public interface HeldSeatView {

    Long getEventId();

    Long getSeatId();

    String getUserId();

    String getIdempotencyKey();

    /** null: süresiz (PAYMENT_PENDING). */
    Long getTtlMs();
}
