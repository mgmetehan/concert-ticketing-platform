package com.concertticketing.notification.email;

import com.concertticketing.notification.dto.EmailMessage;

/** E-posta sağlayıcısı arayüzü. İş mantığı yalnızca buna bağlıdır; mock ya da gerçek adaptör uygular. */
public interface EmailSender {

    /** @throws EmailSendException gönderilemezse (çağıran yeniden dener) */
    void send(EmailMessage message);

    /** Bu {@code emailKey} ile gönderim daha önce tamamlanmış mı? Gönderim ile kayıt arasındaki çökmeyi onarır. */
    boolean alreadySent(String emailKey);
}
