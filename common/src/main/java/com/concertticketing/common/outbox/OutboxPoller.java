package com.concertticketing.common.outbox;

import com.concertticketing.common.event.EventTypes;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Outbox satırlarını Kafka'ya taşır: tek transaction'da {@code FOR UPDATE SKIP LOCKED} ile kilitler, hepsini gönderir,
 * başarılı ön ekin {@code published_at} değerini yazar. Gönderimden sonra commit öncesi çökme tekrar üretir (at-least-once),
 * kayıp üretmez. Tüketiciler {@code eventId} ile dedup eder. Anahtar = aggregate_id (aynı order'ın olayları sıralı).
 */
public class OutboxPoller {

    private static final Logger log = LoggerFactory.getLogger(OutboxPoller.class);
    static final int BATCH_SIZE = 100;
    static final long SEND_TIMEOUT_SECONDS = 10;

    private final OutboxStore store;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate tx;

    public OutboxPoller(OutboxStore store, KafkaTemplate<String, String> kafka, PlatformTransactionManager tm,
                        MeterRegistry meters) {
        this.store = store;
        this.kafka = kafka;
        this.tx = new TransactionTemplate(tm);
        Gauge.builder("outbox.unpublished.count", store, OutboxStore::countUnpublished)
                .description("Kafka'ya henüz taşınmamış outbox satırı").register(meters);
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:200}")
    public void run() {
        try {
            while (pollOnce() == BATCH_SIZE) {
                // birikmiş satır varsa bir sonraki tick'i beklemeden devam et
            }
        } catch (RuntimeException e) {
            log.warn("Outbox poll failed, will retry: {}", e.toString());
        }
    }

    /** @return bu turda yayınlanan satır sayısı */
    public int pollOnce() {
        Integer published = tx.execute(status -> {
            List<OutboxMessage> batch = store.lockUnpublished(BATCH_SIZE);
            if (batch.isEmpty()) {
                return 0;
            }
            List<CompletableFuture<?>> sends = new ArrayList<>(batch.size());
            for (OutboxMessage m : batch) {
                sends.add(kafka.send(EventTypes.topicOf(m.getEventType()), m.getAggregateId(), m.getPayload()));
            }
            List<Long> done = new ArrayList<>(batch.size());
            for (int i = 0; i < batch.size(); i++) {
                if (!awaitSuccess(sends.get(i))) {
                    break; // sıra bozulmasın: ilk hatadan sonrası bir sonraki tura kalır
                }
                done.add(batch.get(i).getId());
            }
            store.markPublished(done);
            return done.size();
        });
        return published == null ? 0 : published;
    }

    private static boolean awaitSuccess(CompletableFuture<?> send) {
        try {
            send.get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            return true;
        } catch (ExecutionException | TimeoutException e) {
            log.warn("Outbox send failed: {}", e.toString());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }
}
