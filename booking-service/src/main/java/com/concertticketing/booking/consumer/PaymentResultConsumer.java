package com.concertticketing.booking.consumer;

import com.concertticketing.booking.service.PaymentFinalizationService;
import com.concertticketing.common.event.EventEnvelope;
import com.concertticketing.common.event.EventTypes;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** payment-events tüketicisi: ince, tüm iş {@link PaymentFinalizationService}'te. */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "app.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class PaymentResultConsumer {

    private final PaymentFinalizationService finalizationService;
    private final JsonMapper mapper;

    @KafkaListener(topics = EventTypes.TOPIC_PAYMENT_EVENTS, groupId = "booking-service")
    public void onMessage(String json) {
        finalizationService.handle(mapper.readValue(json, EventEnvelope.class));
    }
}
