package com.concertticketing.notification.dto;

import com.concertticketing.notification.entity.MockEmail;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import lombok.Getter;

@Getter
public class MockEmailDto {

    private final String emailKey;
    private final String toAddress;
    private final String subject;
    private final String body;
    private final Instant sentAt;

    @JsonCreator
    public MockEmailDto(@JsonProperty("emailKey") String emailKey, @JsonProperty("toAddress") String toAddress,
                        @JsonProperty("subject") String subject, @JsonProperty("body") String body,
                        @JsonProperty("sentAt") Instant sentAt) {
        this.emailKey = emailKey;
        this.toAddress = toAddress;
        this.subject = subject;
        this.body = body;
        this.sentAt = sentAt;
    }

    public static MockEmailDto of(MockEmail e) {
        return new MockEmailDto(e.getEmailKey(), e.getToAddress(), e.getSubject(), e.getBody(), e.getSentAt());
    }
}
