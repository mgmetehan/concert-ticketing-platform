package com.concertticketing.queue.dto;

import lombok.Getter;

@Getter
public class QueueTicketDto {

    private final QueueStatus status;
    private final String queueToken;
    /** WAITING iken sıradaki yer (1 = bir sonraki), diğerlerinde null. */
    private final Long position;
    private final int retryAfterSeconds;
    private final String accessToken;

    public QueueTicketDto(QueueStatus status, String queueToken, Long position, int retryAfterSeconds,
                          String accessToken) {
        this.status = status;
        this.queueToken = queueToken;
        this.position = position;
        this.retryAfterSeconds = retryAfterSeconds;
        this.accessToken = accessToken;
    }
}
