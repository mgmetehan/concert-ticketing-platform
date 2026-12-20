package com.concertticketing.common.outbox;

import org.apache.kafka.common.TopicPartition;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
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
}
