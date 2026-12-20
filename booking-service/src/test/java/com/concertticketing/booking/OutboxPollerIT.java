package com.concertticketing.booking;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.concertticketing.booking.support.AbstractIntegrationTest;
import com.concertticketing.common.event.EventTypes;
import com.concertticketing.common.outbox.JdbcOutboxStore;
import com.concertticketing.common.outbox.OutboxMessage;
import com.concertticketing.common.outbox.OutboxPoller;
import com.concertticketing.common.outbox.OutboxStore;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.testcontainers.kafka.ConfluentKafkaContainer;

class OutboxPollerIT extends AbstractIntegrationTest {

    static final ConfluentKafkaContainer KAFKA = new ConfluentKafkaContainer("confluentinc/cp-kafka:7.5.0");
    static final int ROWS = 1_000;

    static {
        KAFKA.start();
    }

    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PlatformTransactionManager tm;

    String run;
    KafkaTemplate<String, String> kafka;

    @BeforeEach
    void setUp() {
        jdbc.update("delete from outbox");
        run = UUID.randomUUID().toString();
        kafka = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(Map.of(
                ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class,
                ProducerConfig.ACKS_CONFIG, "all",
                ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true)));
        jdbc.batchUpdate("""
                insert into outbox(aggregate_type, aggregate_id, event_type, payload)
                values ('order', ?, ?, ?::jsonb)""", java.util.stream.IntStream.range(0, ROWS)
                .mapToObj(i -> new Object[]{"order-" + (i % 50), EventTypes.ORDER_PAID,
                        "{\"run\":\"" + run + "\",\"n\":" + i + "}"}).toList());
    }

    private OutboxPoller poller(OutboxStore store) {
        return new OutboxPoller(store, kafka, tm, new SimpleMeterRegistry());
    }

    private Set<Integer> consumeSeen() {
        Set<Integer> seen = new HashSet<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "verify-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class))) {
            consumer.subscribe(List.of(EventTypes.TOPIC_ORDER_EVENTS));
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                for (ConsumerRecord<String, String> r : consumer.poll(Duration.ofMillis(300))) {
                    if (r.value().contains(run)) {
                        seen.add(Integer.parseInt(r.value().replaceAll("(?s).*\"n\":\\s*(\\d+).*", "$1")));
                    }
                }
                return seen.size() == ROWS;
            });
        }
        return seen;
    }

    private long unpublished() {
        return jdbc.queryForObject("select count(*) from outbox where published_at is null", Long.class);
    }

    @Test
    void twoConcurrentPollersPublishEveryRow() throws Exception {
        OutboxStore store = new JdbcOutboxStore(jdbc);
        OutboxPoller a = poller(store);
        OutboxPoller b = poller(store);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch go = new CountDownLatch(1);
        for (OutboxPoller p : List.of(a, b)) {
            pool.submit(() -> {
                go.await();
                while (unpublished() > 0) {
                    p.pollOnce();
                }
                return null;
            });
        }
        go.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(60, java.util.concurrent.TimeUnit.SECONDS)).isTrue();

        assertThat(unpublished()).isZero();
        assertThat(consumeSeen()).hasSize(ROWS);
    }

    @Test
    void crashAfterSendLosesNothingAndMayDuplicate() {
        OutboxStore real = new JdbcOutboxStore(jdbc);
        AtomicBoolean crashed = new AtomicBoolean();
        OutboxStore crashingOnce = new OutboxStore() {
            @Override
            public List<OutboxMessage> lockUnpublished(int limit) {
                return real.lockUnpublished(limit);
            }

            @Override
            public void markPublished(Collection<Long> ids) {
                if (crashed.compareAndSet(false, true)) {
                    throw new IllegalStateException("simulated crash after Kafka send");
                }
                real.markPublished(ids);
            }

            @Override
            public long countUnpublished() {
                return real.countUnpublished();
            }
        };
        OutboxPoller poller = poller(crashingOnce);

        assertThatThrownBy(poller::pollOnce).isInstanceOf(IllegalStateException.class);
        assertThat(unpublished()).isEqualTo(ROWS); // commit olmadı, satırlar duruyor

        while (unpublished() > 0) {
            poller.pollOnce();
        }
        assertThat(consumeSeen()).hasSize(ROWS);
    }
}
