package com.concertticketing.notification.service;

import com.concertticketing.common.event.OrderPaidEvent;
import com.concertticketing.notification.dto.MockEmailDto;
import java.util.List;

public interface NotificationService {

    /**
     * {@code OrderPaid} için bilet e-postası. Etkin olarak tek sefer (effectively-once): {@code email_key =
     * orderId:TICKET} tekil. Gönderilemezse exception fırlatır, mesaj yeniden denenir.
     */
    void sendTicketEmail(String messageId, OrderPaidEvent event);

    /** Mock posta kutusu: siparişe giden e-postalar. */
    List<MockEmailDto> sentEmails(long orderId);
}
