package com.concertticketing.booking.service;

public interface HoldSweepService {

    /** Süresi dolmuş HELD order'ları EXPIRED yapar ve koltukları bırakır. @return kapatılan order sayısı */
    int sweepExpiredHolds();
}
