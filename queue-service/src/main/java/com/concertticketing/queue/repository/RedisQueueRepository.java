package com.concertticketing.queue.repository;

import java.time.Instant;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

/** redis-queue erişimi (Lua dahil). Anahtarlar: queue:{e}, qseq:{e}, served:{e}, sale:{e}. */
@Repository
public class RedisQueueRepository {

    public static final String LOTTERY = "LOTTERY";
    public static final String FIFO = "FIFO";

    private final StringRedisTemplate redis;
    private final DefaultRedisScript<Long> joinScript = new DefaultRedisScript<>();

    public RedisQueueRepository(StringRedisTemplate queueRedisTemplate) {
        this.redis = queueRedisTemplate;
        joinScript.setLocation(new ClassPathResource("lua/join.lua"));
        joinScript.setResultType(Long.class);
    }

    public static String queueKey(long eventId) {
        return "queue:" + eventId;
    }

    public static String servedKey(long eventId) {
        return "served:" + eventId;
    }

    /** Satış açılış zamanı (yoksa null: henüz planlanmamış). */
    public Instant getSaleStart(long eventId) {
        String v = redis.opsForValue().get("sale:" + eventId);
        return v == null ? null : Instant.ofEpochMilli(Long.parseLong(v));
    }

    public void setSaleStart(long eventId, Instant at) {
        redis.opsForValue().set("sale:" + eventId, String.valueOf(at.toEpochMilli()));
    }

    /** @return true yeni eklendi, false kullanıcı zaten kuyrukta (kayıt değişmedi) */
    public boolean join(long eventId, String userId, String mode, double randomScore, long windowMs) {
        Long added = redis.execute(joinScript, List.of(queueKey(eventId), "qseq:" + eventId), userId, mode,
                String.valueOf(randomScore), String.valueOf(windowMs));
        return added != null && added == 1;
    }

    /** 0 tabanlı sıra; üye yoksa null. */
    public Long rank(long eventId, String userId) {
        return redis.opsForZSet().rank(queueKey(eventId), userId);
    }

    public long served(long eventId) {
        String v = redis.opsForValue().get(servedKey(eventId));
        return v == null ? 0 : Long.parseLong(v);
    }

    public long queueSize(long eventId) {
        Long n = redis.opsForZSet().zCard(queueKey(eventId));
        return n == null ? 0 : n;
    }
}
