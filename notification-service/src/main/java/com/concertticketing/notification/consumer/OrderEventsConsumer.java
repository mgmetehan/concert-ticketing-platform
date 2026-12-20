package com.concertticketing.notification.consumer;

import com.concertticketing.common.event.EventEnvelope;
import com.concertticketing.common.event.EventTypes;
import com.concertticketing.common.event.OrderPaidEvent;
import com.concertticketing.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** order-events içinden yalnızca OrderPaid ile ilgilenir. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class OrderEventsConsumer {

    private final NotificationService notificationService;
    private final JsonMapper mapper;

    @KafkaListener(topics = EventTypes.TOPIC_ORDER_EVENTS, groupId = "notification-service")
    public void onMessage(String json) {
        EventEnvelope envelope = mapper.readValue(json, EventEnvelope.class);
        if (EventTypes.ORDER_PAID.equals(envelope.getType())) {
            notificationService.sendTicketEmail(envelope.getEventId(), envelope.payloadAs(mapper, OrderPaidEvent.class));
        }
    }
}
