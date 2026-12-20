package com.concertticketing.booking.service;

import com.concertticketing.common.event.EventEnvelope;

/** payment-events sonucunu order'a yansıtır. Her çağrı at-least-once teslimata karşı eventId ile tekilleştirilir. */
public interface PaymentFinalizationService {

    /** PaymentSucceeded / PaymentFailed zarfını işler; diğer tipler yok sayılır. */
    void handle(EventEnvelope envelope);
}
