package com.concertticketing.reporting.config;

import com.concertticketing.common.messaging.JdbcProcessedMessages;
import com.concertticketing.common.outbox.KafkaErrorHandlers;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;

@Configuration
public class MessagingConfig {

    @Bean
    public JdbcProcessedMessages processedMessages(JdbcTemplate jdbcTemplate) {
        return new JdbcProcessedMessages(jdbcTemplate);
    }

    /** Tüketici hataları: 3 deneme, sonra order-events.DLT. Testlerde {@code app.jobs.enabled=false}. */
    @Bean
    @ConditionalOnProperty(name = "app.jobs.enabled", havingValue = "true", matchIfMissing = true)
    public CommonErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafka) {
        return KafkaErrorHandlers.retryThenDeadLetter(kafka);
    }
}
