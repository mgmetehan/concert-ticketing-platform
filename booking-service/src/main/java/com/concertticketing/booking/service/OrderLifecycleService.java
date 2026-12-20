package com.concertticketing.booking.service;

import com.concertticketing.booking.dto.OrderDto;

public interface OrderLifecycleService {

    /** Kullanıcı hold'u bırakır: HELD → CANCELLED, koltuklar serbest, outbox HoldReleased. */
    OrderDto cancelHold(long orderId, String userId);

    OrderDto getOrder(long orderId, String userId);

    /** Süresi dolmuş HELD order'ı EXPIRED yapar, koltukları bırakır, HoldExpired yazar. @return bu çağrı yaptıysa true */
    boolean expireHeldOrder(long orderId);

    /** Kullanıcının bu etkinlikteki süresi dolmuş (süpürülmemiş) HELD order'larını hemen kapatır. */
    void expireStaleHeldOrders(String userId, long eventId);
}
