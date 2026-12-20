package com.concertticketing.booking.config;

import com.concertticketing.common.outbox.JdbcOutboxStore;
import com.concertticketing.common.outbox.OutboxPoller;
import com.concertticketing.common.outbox.OutboxStore;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/** Outbox → Kafka taşıyıcısı. Testlerde {@code app.jobs.enabled=false}: poller elle kurulur. */
@Configuration
@ConditionalOnProperty(name = "app.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class OutboxConfig {

    @Bean
    public OutboxStore outboxStore(JdbcTemplate jdbcTemplate) {
        return new JdbcOutboxStore(jdbcTemplate);
    }

    @Bean
    public OutboxPoller outboxPoller(OutboxStore store, KafkaTemplate<String, String> kafka,
                                     PlatformTransactionManager tm, MeterRegistry meters) {
        return new OutboxPoller(store, kafka, tm, meters);
    }
}
