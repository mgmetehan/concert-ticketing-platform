package com.concertticketing.notification.config;

import com.concertticketing.common.messaging.JdbcProcessedMessages;
import com.concertticketing.common.outbox.KafkaErrorHandlers;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration
@EnableConfigurationProperties(KafkaRetryProperties.class)
public class MessagingConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public JdbcProcessedMessages processedMessages(JdbcTemplate jdbcTemplate) {
        return new JdbcProcessedMessages(jdbcTemplate);
    }

    @Bean
    public TransactionTemplate transactionTemplate(PlatformTransactionManager tm) {
        return new TransactionTemplate(tm);
    }

    /** Tüketici hataları: 5 deneme, üstel bekleme, sonra order-events.DLT. Testlerde {@code app.jobs.enabled=false}. */
    @Bean
    @ConditionalOnProperty(name = "app.jobs.enabled", havingValue = "true", matchIfMissing = true)
    public CommonErrorHandler kafkaErrorHandler(KafkaTemplate<String, String> kafka, KafkaRetryProperties retry) {
        return KafkaErrorHandlers.exponentialThenDeadLetter(kafka, retry.getMaxAttempts(), retry.getInitialMs(),
                retry.getMultiplier(), retry.getMaxMs());
    }
}
