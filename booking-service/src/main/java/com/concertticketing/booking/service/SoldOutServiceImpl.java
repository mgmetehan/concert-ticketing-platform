package com.concertticketing.booking.service;

import com.concertticketing.booking.outbox.OutboxWriter;
import com.concertticketing.booking.repository.EventSeatRepository;
import com.concertticketing.common.event.EventSoldOutEvent;
import com.concertticketing.common.event.EventTypes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ödeme işleminin commit'inden SONRA ayrı transaction'da çalışır: aynı anda biten son iki ödeme birbirinin
 * uncommitted koltuğunu görüp ikisi de susmasın. Çift duyuru zararsızdır (queue-service işareti idempotent yazar).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SoldOutServiceImpl implements SoldOutService {

    private static final String AGGREGATE = "event";

    private final EventSeatRepository eventSeatRepository;
    private final OutboxWriter outbox;

    @Override
    // afterCommit içinden çağrılır: REQUIRED olsa zaten commit olmuş transaction'a katılır ve yazı kaybolurdu
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void announceIfSoldOut(long eventId) {
        if (eventSeatRepository.existsUnsold(eventId)) {
            return;
        }
        log.info("Event {} is sold out", eventId);
        outbox.append(AGGREGATE, String.valueOf(eventId), EventTypes.EVENT_SOLD_OUT, new EventSoldOutEvent(eventId));
    }
}
