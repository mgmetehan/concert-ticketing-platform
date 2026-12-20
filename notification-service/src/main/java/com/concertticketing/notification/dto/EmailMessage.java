package com.concertticketing.notification.dto;

import static com.concertticketing.common.util.Require.notBlank;

import lombok.Getter;

@Getter
public class EmailMessage {

    private final String emailKey;
    private final String to;
    private final String subject;
    private final String body;

    public EmailMessage(String emailKey, String to, String subject, String body) {
        this.emailKey = notBlank(emailKey, "emailKey");
        this.to = notBlank(to, "to");
        this.subject = notBlank(subject, "subject");
        this.body = notBlank(body, "body");
    }
}
