package com.concertticketing.notification.service;

import com.concertticketing.common.event.OrderPaidEvent;
import com.concertticketing.common.messaging.JdbcProcessedMessages;
import com.concertticketing.notification.dto.EmailMessage;
import com.concertticketing.notification.dto.MockEmailDto;
import com.concertticketing.notification.email.EmailSender;
import com.concertticketing.notification.entity.EmailDispatchStatus;
import com.concertticketing.notification.repository.EmailDispatchRepository;
import com.concertticketing.notification.repository.MockEmailRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Gönderim bilinçli olarak transaction dışındadır (dış çağrı transaction tutmaz): hak alma ve "gönderildi"
 * işareti ayrı kısa transaction'lardır. Aradaki çökme {@code SENDING} kaydı bırakır; yeniden denemede
 * {@link EmailSender#alreadySent} ile kontrol edilir.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationServiceImpl implements NotificationService {

    static final String CONSUMER = "notification-service";

    private final EmailSender sender;
    private final EmailDispatchRepository dispatches;
    private final MockEmailRepository mailbox;
    private final JdbcProcessedMessages processed;
    private final TransactionTemplate tx;

    @Override
    public void sendTicketEmail(String messageId, OrderPaidEvent event) {
        if (processed.exists(CONSUMER, messageId)) {
            return;
        }
        if (event.getContactEmail() == null || event.getContactEmail().isBlank()) {
            log.info("Order {} has no contact email, skipping ticket email", event.getOrderId());
            processed.markIfNew(CONSUMER, messageId);
            return;
        }
        String emailKey = event.getOrderId() + ":TICKET";
        boolean claimed = Boolean.TRUE.equals(tx.execute(s -> dispatches.claim(emailKey, event.getOrderId()) == 1));
        if (!claimed && alreadyDelivered(emailKey)) {
            finish(emailKey, messageId);
            return;
        }
        sender.send(new EmailMessage(emailKey, event.getContactEmail(), "Your tickets for event " + event.getEventId(),
                body(event)));
        finish(emailKey, messageId);
    }

    @Override
    public List<MockEmailDto> sentEmails(long orderId) {
        return mailbox.findByEmailKeyStartingWithOrderByIdAsc(orderId + ":").stream().map(MockEmailDto::of).toList();
    }

    /** SENT ise tamam; SENDING ise önceki deneme gönderimi bitirmiş olabilir, gönderici onaylarsa tekrar yollanmaz. */
    private boolean alreadyDelivered(String emailKey) {
        return dispatches.findByEmailKey(emailKey)
                .map(d -> d.getStatus() == EmailDispatchStatus.SENT || sender.alreadySent(emailKey))
                .orElse(false);
    }

    private void finish(String emailKey, String messageId) {
        tx.executeWithoutResult(s -> {
            dispatches.markSent(emailKey);
            processed.markIfNew(CONSUMER, messageId);
        });
    }

    private static String body(OrderPaidEvent event) {
        return "Order " + event.getOrderId() + " is confirmed. Seats: " + event.getSeatIds() + ". Total: "
                + event.getTotalCents() / 100.0;
    }
}
