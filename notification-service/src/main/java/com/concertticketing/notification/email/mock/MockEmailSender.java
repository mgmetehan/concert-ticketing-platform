package com.concertticketing.notification.email.mock;

import com.concertticketing.notification.dto.EmailMessage;
import com.concertticketing.notification.dto.MockEmailConfigRequest;
import com.concertticketing.notification.email.EmailSendException;
import com.concertticketing.notification.email.EmailSender;
import com.concertticketing.notification.entity.MockEmail;
import com.concertticketing.notification.repository.MockEmailRepository;
import java.time.Clock;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicReference;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** SMTP yok: e-postayı {@code mock_emails}'e yazar (alıcı adresi loglanmaz). */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.external.email.mode", havingValue = "mock", matchIfMissing = true)
public class MockEmailSender implements EmailSender, MockEmailControl {

    private final MockEmailRepository mailbox;
    private final Clock clock;
    private final AtomicReference<MockEmailSettings> settings;

    public MockEmailSender(MockEmailRepository mailbox, Clock clock,
                           @Value("${app.mock.email.fail-rate:0}") double failRate,
                           @Value("${app.mock.email.latency-ms:0}") long latencyMs) {
        this.mailbox = mailbox;
        this.clock = clock;
        this.settings = new AtomicReference<>(new MockEmailSettings(failRate, latencyMs));
    }

    @Override
    public void send(EmailMessage message) {
        MockEmailSettings s = settings.get();
        if (s.getLatencyMs() > 0) {
            try {
                Thread.sleep(s.getLatencyMs());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new EmailSendException("Interrupted while sending");
            }
        }
        if (ThreadLocalRandom.current().nextDouble() < s.getFailRate()) {
            throw new EmailSendException("Mock email provider failure for " + message.getEmailKey());
        }
        MockEmail mail = new MockEmail();
        mail.setEmailKey(message.getEmailKey());
        mail.setToAddress(message.getTo());
        mail.setSubject(message.getSubject());
        mail.setBody(message.getBody());
        mail.setSentAt(clock.instant());
        mailbox.save(mail);
        log.info("Mock email sent: key={}", message.getEmailKey());
    }

    @Override
    public boolean alreadySent(String emailKey) {
        return mailbox.existsByEmailKey(emailKey);
    }

    @Override
    public MockEmailSettings settings() {
        return settings.get();
    }

    @Override
    public MockEmailSettings update(MockEmailConfigRequest patch) {
        return settings.updateAndGet(cur -> new MockEmailSettings(
                patch.getFailRate() != null ? patch.getFailRate() : cur.getFailRate(),
                patch.getLatencyMs() != null ? patch.getLatencyMs() : cur.getLatencyMs()));
    }
}
