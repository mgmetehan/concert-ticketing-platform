package com.concertticketing.catalog.snapshot;

public interface AvailabilitySnapshotService {

    /** Tüm etkinlikler için redis-inventory'den yeni snapshot üretir. */
    void refreshAll();

    /** Bellekteki snapshot; yoksa bir kez senkron üretir. Etkinlik yoksa NotFoundException. */
    AvailabilitySnapshot get(Long eventId);
}
