package com.concertticketing.queue.config;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.Timer;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * Waiting room zayıf noktaları. {@code queue_served} ve {@code queue_active_sessions} admission controller her
 * adımda günceller (scrape Redis'e gitmez); {@code queue_poll_seconds} status isteğinin süresidir.
 */
@Component
public class QueueMetrics {

    private final MeterRegistry registry;
    private final Timer poll;
    private final Map<Long, AtomicLong> served = new ConcurrentHashMap<>();
    private final Map<Long, AtomicLong> active = new ConcurrentHashMap<>();

    public QueueMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.poll = Timer.builder("queue.poll").publishPercentileHistogram()
                .description("Kuyruk status isteği süresi").register(registry);
    }

    public <T> T timePoll(Supplier<T> call) {
        return poll.record(call);
    }

    public void update(long eventId, long servedValue, long activeValue) {
        holder(served, "queue.served", "Admission controller'ın çağırdığı kişi sayısı", eventId).set(servedValue);
        holder(active, "queue.active.sessions", "Aktif (satın alma yapabilen) oturum sayısı", eventId)
                .set(activeValue);
    }

    private AtomicLong holder(Map<Long, AtomicLong> map, String name, String description, long eventId) {
        return map.computeIfAbsent(eventId, id -> {
            AtomicLong value = new AtomicLong();
            Gauge.builder(name, value, AtomicLong::get).tags(Tags.of("event", String.valueOf(id)))
                    .description(description).register(registry);
            return value;
        });
    }
}
