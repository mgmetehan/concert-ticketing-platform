package com.concertticketing.common.outbox;

import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.ExponentialBackOffWithMaxRetries;
import org.springframework.util.backoff.FixedBackOff;

/** Tüketici hata politikası: 3 deneme (1 sn arayla), sonra {@code <topic>.DLT} (tek partition) ve devam. */
public final class KafkaErrorHandlers {

    private KafkaErrorHandlers() {
    }

    public static DefaultErrorHandler retryThenDeadLetter(KafkaOperations<?, ?> template) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template,
                (record, ex) -> new TopicPartition(record.topic() + ".DLT", 0));
        return new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 2));
    }

    /** {@code maxAttempts} deneme, aralar üstel (initial x multiplier, en çok max), sonra {@code <topic>.DLT}. */
    public static DefaultErrorHandler exponentialThenDeadLetter(KafkaOperations<?, ?> template, int maxAttempts,
                                                                long initialMs, double multiplier, long maxMs) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(template,
                (record, ex) -> new TopicPartition(record.topic() + ".DLT", 0));
        ExponentialBackOffWithMaxRetries backOff = new ExponentialBackOffWithMaxRetries(maxAttempts - 1);
        backOff.setInitialInterval(initialMs);
        backOff.setMultiplier(multiplier);
        backOff.setMaxInterval(maxMs);
        return new DefaultErrorHandler(recoverer, backOff);
    }
}
