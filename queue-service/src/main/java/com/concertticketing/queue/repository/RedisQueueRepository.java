package com.concertticketing.queue.repository;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

/** redis-queue erişimi (Lua dahil). Anahtarlar: queue:{e}, qseq:{e}, served:{e}, sale:{e}. */
@Repository
public class RedisQueueRepository {

    public static final String LOTTERY = "LOTTERY";
    public static final String FIFO = "FIFO";
    static final String EVENTS_KEY = "queue:events";

    private final StringRedisTemplate redis;
    private final DefaultRedisScript<Long> joinScript = script("lua/join.lua");
    private final DefaultRedisScript<Long> admitScript = script("lua/admit.lua");
    private final DefaultRedisScript<Long> claimScript = script("lua/claim.lua");
    private final DefaultRedisScript<Long> requeueScript = script("lua/requeue.lua");

    public RedisQueueRepository(StringRedisTemplate queueRedisTemplate) {
        this.redis = queueRedisTemplate;
    }

    private static DefaultRedisScript<Long> script(String path) {
        DefaultRedisScript<Long> s = new DefaultRedisScript<>();
        s.setLocation(new ClassPathResource(path));
        s.setResultType(Long.class);
        return s;
    }

    public static String activeKey(long eventId) {
        return "active:" + eventId;
    }

    public static String pauseKey(long eventId) {
        return "pause:" + eventId;
    }

    public static String queueKey(long eventId) {
        return "queue:" + eventId;
    }

    public static String soldOutKey(long eventId) {
        return "soldout:" + eventId;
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
        redis.opsForSet().add(EVENTS_KEY, String.valueOf(eventId));
    }

    /** Admission controller'ın döneceği etkinlikler. */
    public Set<Long> eventIds() {
        Set<String> ids = redis.opsForSet().members(EVENTS_KEY);
        return ids == null ? Set.of() : ids.stream().map(Long::parseLong).collect(Collectors.toSet());
    }

    /** @return güncel served; pause varsa -1 (ilerletilmedi) */
    public long admit(long eventId, long nowMs, int cap, int step) {
        Long served = redis.execute(admitScript,
                List.of(activeKey(eventId), servedKey(eventId), pauseKey(eventId), queueKey(eventId)),
                String.valueOf(nowMs), String.valueOf(cap), String.valueOf(step));
        return served == null ? 0 : served;
    }

    /** @return oturum bitişi (ms); aktif tavan doluysa -1 */
    public long claim(long eventId, String userId, long nowMs, long expiresAtMs, int cap) {
        Long expiry = redis.execute(claimScript, List.of(activeKey(eventId)), userId, String.valueOf(nowMs),
                String.valueOf(expiresAtMs), String.valueOf(cap));
        return expiry == null ? -1 : expiry;
    }

    /** @return kullanıcının yeni 0 tabanlı sırası */
    public long requeue(long eventId, String userId, long windowMs) {
        Long rank = redis.execute(requeueScript, List.of(queueKey(eventId), "qseq:" + eventId), userId,
                String.valueOf(windowMs));
        return rank == null ? 0 : rank;
    }

    /** Aktif oturumun bitiş ms'i; aktif değilse 0. */
    public long activeExpiry(long eventId, String userId) {
        Double score = redis.opsForZSet().score(activeKey(eventId), userId);
        return score == null ? 0 : score.longValue();
    }

    public void removeActive(long eventId, String userId) {
        redis.opsForZSet().remove(activeKey(eventId), userId);
    }

    public long activeCount(long eventId) {
        Long n = redis.opsForZSet().zCard(activeKey(eventId));
        return n == null ? 0 : n;
    }

    public void setPaused(long eventId, boolean paused) {
        if (paused) {
            redis.opsForValue().set(pauseKey(eventId), "1");
        } else {
            redis.delete(pauseKey(eventId));
        }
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

    public void markSoldOut(long eventId) {
        redis.opsForValue().set(soldOutKey(eventId), "1");
    }

    public boolean isSoldOut(long eventId) {
        return Boolean.TRUE.equals(redis.hasKey(soldOutKey(eventId)));
    }

    public long queueSize(long eventId) {
        Long n = redis.opsForZSet().zCard(queueKey(eventId));
        return n == null ? 0 : n;
    }
}
