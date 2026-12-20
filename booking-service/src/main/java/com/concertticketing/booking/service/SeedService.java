package com.concertticketing.booking.service;

public interface SeedService {

    /** Etkinlik yoksa venue, koltuk ve event_seats yazar. Zaten varsa hiçbir şey yapmaz. @return yazıldıysa true */
    boolean seed();
}
