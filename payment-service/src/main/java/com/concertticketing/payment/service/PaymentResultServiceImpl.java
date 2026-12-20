package com.concertticketing.payment.service;

import com.concertticketing.common.event.EventTypes;
import com.concertticketing.common.event.PaymentFailedEvent;
import com.concertticketing.common.event.PaymentSucceededEvent;
import com.concertticketing.common.exception.NotFoundException;
import com.concertticketing.common.exception.ValidationException;
import com.concertticketing.common.outbox.JdbcOutboxWriter;
import com.concertticketing.payment.dto.WebhookPayload;
import com.concertticketing.payment.entity.Payment;
import com.concertticketing.payment.entity.PaymentStatus;
import com.concertticketing.payment.provider.ProviderStatus;
import com.concertticketing.payment.repository.PaymentEventRepository;
import com.concertticketing.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

@Service
@RequiredArgsConstructor
public class PaymentResultServiceImpl implements PaymentResultService {

    private static final String AGGREGATE = "payment";

    private final PaymentRepository paymentRepository;
    private final PaymentEventRepository eventRepository;
    private final JdbcOutboxWriter outbox;
    private final JsonMapper mapper;

    @Override
    @Transactional
    public boolean handleWebhook(String rawBody) {
        WebhookPayload payload = parse(rawBody);
        Payment payment = paymentRepository.findByIdempotencyKey(payload.getIdempotencyKey())
                .orElseThrow(() -> new NotFoundException("Unknown payment for webhook"));
        if (eventRepository.insertIfAbsent(payment.getId(), payload.getEventId(), payload.getStatus().name(),
                rawBody) == 0) {
            return false;
        }
        paymentRepository.attachProviderRef(payment.getId(), payload.getProviderRef());
        settleInTx(payment.getId(), payload.getStatus());
        return true;
    }

    @Override
    @Transactional
    public boolean settle(Long paymentId, ProviderStatus outcome) {
        return settleInTx(paymentId, outcome);
    }

    private boolean settleInTx(Long paymentId, ProviderStatus outcome) {
        PaymentStatus target = switch (outcome) {
            case SUCCEEDED -> PaymentStatus.SUCCEEDED;
            case FAILED -> PaymentStatus.FAILED;
            case UNKNOWN -> throw new IllegalArgumentException("UNKNOWN is not a final outcome");
        };
        if (paymentRepository.settle(paymentId, target.name()) == 0) {
            return false;
        }
        Payment payment = paymentRepository.findById(paymentId).orElseThrow();
        if (target == PaymentStatus.SUCCEEDED) {
            outbox.append(AGGREGATE, String.valueOf(payment.getOrderId()), EventTypes.PAYMENT_SUCCEEDED,
                    new PaymentSucceededEvent(payment.getId(), payment.getOrderId(), payment.getProviderRef(),
                            payment.getAmountCents()));
        } else {
            outbox.append(AGGREGATE, String.valueOf(payment.getOrderId()), EventTypes.PAYMENT_FAILED,
                    new PaymentFailedEvent(payment.getId(), payment.getOrderId(), "provider declined the payment"));
        }
        return true;
    }

    private WebhookPayload parse(String rawBody) {
        try {
            return mapper.readValue(rawBody, WebhookPayload.class);
        } catch (JacksonException e) {
            throw new ValidationException("Malformed webhook payload");
        }
    }
}
