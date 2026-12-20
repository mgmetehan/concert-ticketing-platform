package com.concertticketing.booking.service;

public interface InventoryReconciler {

    /** redis-inventory anahtarlarını PostgreSQL'den yeniden yazar. @return yazılan anahtar sayısı */
    int rebuild();
}
