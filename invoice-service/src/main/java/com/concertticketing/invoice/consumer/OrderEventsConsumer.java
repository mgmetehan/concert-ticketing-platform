package com.concertticketing.invoice.consumer;

import com.concertticketing.common.event.EventEnvelope;
import com.concertticketing.common.event.EventTypes;
import com.concertticketing.common.event.OrderPaidEvent;
import com.concertticketing.invoice.service.InvoiceService;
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

    private final InvoiceService invoiceService;
    private final JsonMapper mapper;

    @KafkaListener(topics = EventTypes.TOPIC_ORDER_EVENTS, groupId = "invoice-service")
    public void onMessage(String json) {
        EventEnvelope envelope = mapper.readValue(json, EventEnvelope.class);
        if (EventTypes.ORDER_PAID.equals(envelope.getType())) {
            invoiceService.issueFor(envelope.getEventId(), envelope.payloadAs(mapper, OrderPaidEvent.class));
        }
    }
}
