package com.concertticketing.notification.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.kafka.retry")
public class KafkaRetryProperties {

    private int maxAttempts = 5;
    private long initialMs = 1000;
    private double multiplier = 2.0;
    private long maxMs = 30_000;
}
