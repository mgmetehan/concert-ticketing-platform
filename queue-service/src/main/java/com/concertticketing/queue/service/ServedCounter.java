package com.concertticketing.queue.service;

import com.concertticketing.queue.config.QueueProperties;
import com.concertticketing.queue.repository.RedisQueueRepository;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/**
 * {@code served:{e}} değerini bellekte tutar; Redis'e en fazla servedCacheMs'de bir gidilir, böylece poll başına Redis
 * komutu yoktur. Redis erişilemezse eski değer kullanılmaz (fail-closed): istisna yukarı çıkar.
 */
@Component
public class ServedCounter {

    private record Cached(long value, long expiresAtNanos) {
    }

    private final RedisQueueRepository repository;
    private final long ttlNanos;
    private final Map<Long, Cached> cache = new ConcurrentHashMap<>();

    public ServedCounter(RedisQueueRepository repository, QueueProperties properties) {
        this.repository = repository;
        this.ttlNanos = properties.getServedCacheMs() * 1_000_000L;
    }

    public long get(long eventId) {
        long now = System.nanoTime();
        Cached c = cache.get(eventId);
        if (c != null && now - c.expiresAtNanos() < 0) {
            return c.value();
        }
        long fresh = repository.served(eventId); // hata fırlarsa cache dokunulmaz ve bayat değer dönmez
        cache.put(eventId, new Cached(fresh, now + ttlNanos));
        return fresh;
    }
}
