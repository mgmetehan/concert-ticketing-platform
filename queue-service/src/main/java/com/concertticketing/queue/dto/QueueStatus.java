package com.concertticketing.queue.dto;

public enum QueueStatus {
    /** Çekiliş penceresi sürüyor; sıra henüz belli değil. */
    LOTTERY,
    /** Sırada bekliyor; position > 0. */
    WAITING,
    /** Sıra geldi (T24'te accessToken ile birlikte). */
    ADMITTED,
    /** Etkinliğin tüm koltukları satıldı; beklemenin anlamı kalmadı. */
    SOLD_OUT
}
