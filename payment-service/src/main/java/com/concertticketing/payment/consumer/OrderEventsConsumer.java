package com.concertticketing.payment.consumer;

import com.concertticketing.common.event.EventEnvelope;
import com.concertticketing.common.event.EventTypes;
import com.concertticketing.common.event.RefundRequestedEvent;
import com.concertticketing.payment.service.RefundService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** order-events içinden yalnızca RefundRequested ile ilgilenir; geri kalanı atlar. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class OrderEventsConsumer {

    private final RefundService refundService;
    private final JsonMapper mapper;

    @KafkaListener(topics = EventTypes.TOPIC_ORDER_EVENTS, groupId = "payment-service")
    public void onMessage(String json) {
        EventEnvelope envelope = mapper.readValue(json, EventEnvelope.class);
        if (EventTypes.REFUND_REQUESTED.equals(envelope.getType())) {
            refundService.refundOrder(envelope.payloadAs(mapper, RefundRequestedEvent.class).getOrderId());
        }
    }
}
