package com.concertticketing.booking.service;

import java.util.Collection;

public interface SeatAllocationService {

    /**
     * Koltukları tek transaction'da siparişe bağlar (CAS). Etkilenen satır sayısı istenenden azsa tümü rollback olur
     * ve {@code ConflictException} (details.unavailableSeatIds) fırlatılır.
     */
    void holdSeats(long eventId, Collection<Long> seatIds, long orderId, int ttlSeconds);
}
