package com.concertticketing.queue.service;

import com.concertticketing.queue.dto.QueueTicketDto;

public interface QueueService {

    /** Kuyruğa katılır (idempotent). Satış başlamadıysa TooEarlyException (425). */
    QueueTicketDto join(long eventId, String userId);

    /** queueToken ile sıra durumu. Rank donduktan sonra Redis'e gitmez. */
    QueueTicketDto status(long eventId, String userId, String queueToken);

    /** Satış açılış zamanını yazar (admin). */
    void scheduleSale(long eventId, java.time.Instant saleStartsAt);
}
