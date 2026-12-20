package com.concertticketing.common.util;

/** redis-inventory koltuk anahtarı: {@code seat:{eventId}:{seatId}} (booking yazar, catalog okur). */
public final class SeatKeys {

    public static final String SOLD = "SOLD";

    private SeatKeys() {
    }

    public static String key(long eventId, long seatId) {
        return "seat:" + eventId + ":" + seatId;
    }
}
