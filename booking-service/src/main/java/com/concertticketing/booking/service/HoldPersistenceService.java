package com.concertticketing.booking.service;

import com.concertticketing.booking.dto.OrderDto;
import java.util.List;

public interface HoldPersistenceService {

    /** Tek PostgreSQL transaction'ında order (HELD) yazar ve koltukları CAS ile bağlar; çakışmada rollback. */
    OrderDto persistHold(long eventId, String userId, String idempotencyKey, String contactEmail,
                         List<Long> seatIds);
}
