package com.concertticketing.queue.consumer;

import com.concertticketing.common.event.EventEnvelope;
import com.concertticketing.common.event.EventTypes;
import com.concertticketing.common.event.EventSoldOutEvent;
import com.concertticketing.common.event.HoldExpiredEvent;
import com.concertticketing.common.event.HoldReleasedEvent;
import com.concertticketing.common.event.OrderPaidEvent;
import com.concertticketing.queue.admission.AdmissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Satın alma sonuçlanınca (ödendi, süre doldu, bırakıldı) aktif oturumu serbest bırakır; EventSoldOut'ta kuyruğu kapatır. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class OrderEventsConsumer {

    private final AdmissionService admissionService;
    private final JsonMapper mapper;

    @KafkaListener(topics = EventTypes.TOPIC_ORDER_EVENTS, groupId = "queue-service")
    public void onMessage(String json) {
        EventEnvelope envelope = mapper.readValue(json, EventEnvelope.class);
        switch (envelope.getType()) {
            case EventTypes.ORDER_PAID -> {
                OrderPaidEvent e = envelope.payloadAs(mapper, OrderPaidEvent.class);
                admissionService.release(e.getEventId(), e.getUserId());
            }
            case EventTypes.HOLD_EXPIRED -> {
                HoldExpiredEvent e = envelope.payloadAs(mapper, HoldExpiredEvent.class);
                admissionService.release(e.getEventId(), e.getUserId());
            }
            case EventTypes.HOLD_RELEASED -> {
                HoldReleasedEvent e = envelope.payloadAs(mapper, HoldReleasedEvent.class);
                admissionService.release(e.getEventId(), e.getUserId());
            }
            case EventTypes.EVENT_SOLD_OUT ->
                    admissionService.markSoldOut(envelope.payloadAs(mapper, EventSoldOutEvent.class).getEventId());
            default -> { }
        }
    }
}
