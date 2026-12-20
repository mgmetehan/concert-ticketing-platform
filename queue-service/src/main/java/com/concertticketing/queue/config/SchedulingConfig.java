package com.concertticketing.queue.config;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.redis.spring.RedisLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Zamanlanmış işleri ve Redis tabanlı ShedLock'u açar. Testlerde {@code app.jobs.enabled=false}. */
@Configuration
@EnableScheduling
@EnableSchedulerLock(defaultLockAtMostFor = "PT30S")
@ConditionalOnProperty(name = "app.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class SchedulingConfig {

    @Bean
    public LockProvider lockProvider(RedisConnectionFactory queueConnectionFactory) {
        return new RedisLockProvider(queueConnectionFactory, "queue-service");
    }

    @Bean
    public org.springframework.kafka.listener.CommonErrorHandler kafkaErrorHandler(
            org.springframework.kafka.core.KafkaTemplate<String, String> kafka) {
        return com.concertticketing.common.outbox.KafkaErrorHandlers.retryThenDeadLetter(kafka);
    }
}
