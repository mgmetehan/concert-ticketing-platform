package com.concertticketing.queue.service;

import com.concertticketing.queue.config.QueueProperties;
import com.concertticketing.queue.repository.RedisQueueRepository;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * {@code soldout:{e}} işareti. Tükenme geri dönmez: "evet" bellekte kalıcıdır, "hayır" en fazla servedCacheMs
 * önbelleklenir, böylece poll başına Redis komutu olmaz. Redis erişilemezse istisna yukarı çıkar (fail-closed).
 */
@Component
public class SoldOutFlag {

    private final RedisQueueRepository repository;
    private final long ttlNanos;
    private final Set<Long> soldOut = ConcurrentHashMap.newKeySet();
    private final Map<Long, Long> notSoldOutUntil = new ConcurrentHashMap<>();

    public SoldOutFlag(RedisQueueRepository repository, QueueProperties properties) {
        this.repository = repository;
        this.ttlNanos = properties.getServedCacheMs() * 1_000_000L;
    }

    public boolean isSoldOut(long eventId) {
        if (soldOut.contains(eventId)) {
            return true;
        }
        long now = System.nanoTime();
        Long until = notSoldOutUntil.get(eventId);
        if (until != null && now - until < 0) {
            return false;
        }
        if (repository.isSoldOut(eventId)) {
            soldOut.add(eventId);
            return true;
        }
        notSoldOutUntil.put(eventId, now + ttlNanos);
        return false;
    }
}
