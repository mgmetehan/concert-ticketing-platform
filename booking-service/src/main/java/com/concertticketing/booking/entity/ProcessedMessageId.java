package com.concertticketing.booking.entity;

import jakarta.persistence.Embeddable;
import java.io.Serializable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Embeddable
@Getter
@Setter
@NoArgsConstructor
@EqualsAndHashCode
public class ProcessedMessageId implements Serializable {

    private String consumer;

    private String messageId;

    public ProcessedMessageId(String consumer, String messageId) {
        this.consumer = consumer;
        this.messageId = messageId;
    }
}
