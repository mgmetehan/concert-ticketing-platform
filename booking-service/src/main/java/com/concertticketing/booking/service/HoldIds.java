package com.concertticketing.booking.service;

/**
 * Redis'teki hold sahibi kimliği. Order id'si Redis yazımından sonra belli olduğu için kullanıcı + Idempotency-Key'den
 * türetilir; böylece tekrarlanan istek aynı holdId'yi üretir ve order'dan geri hesaplanabilir.
 */
public final class HoldIds {

    private HoldIds() {
    }

    public static String of(String userId, String idempotencyKey) {
        return userId + ":" + idempotencyKey;
    }
}
