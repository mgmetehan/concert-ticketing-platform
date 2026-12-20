package com.concertticketing.booking.service;

public interface SoldOutService {

    /** Etkinlikte SOLD olmayan koltuk kalmadıysa {@code EventSoldOut} olayını outbox'a yazar. */
    void announceIfSoldOut(long eventId);
}
