package com.concertticketing.booking.repository.redis;

import com.concertticketing.common.util.SeatKeys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.types.Expiration;
import org.springframework.data.redis.connection.RedisStringCommands.SetOption;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

/**
 * redis-inventory üzerinde atomik Lua işlemleri. Anahtar: {@code seat:{eventId}:{seatId}} = holdId (TTL'li) veya SOLD.
 * Redis hızlı birinci filtredir; son söz PostgreSQL'dedir.
 */
@Repository
public class RedisSeatInventoryRepository {

    public static final String SOLD = SeatKeys.SOLD;

    private final StringRedisTemplate redis;
    private final DefaultRedisScript<List> tryHoldScript = script("lua/try_hold.lua", List.class);
    private final DefaultRedisScript<Long> confirmHoldScript = script("lua/confirm_hold.lua", Long.class);
    private final DefaultRedisScript<Long> releaseScript = script("lua/release.lua", Long.class);
    private final DefaultRedisScript<Long> markSoldScript = script("lua/mark_sold.lua", Long.class);

    public RedisSeatInventoryRepository(@Qualifier("inventoryRedisTemplate")
                                        StringRedisTemplate redis) {
        this.redis = redis;
    }

    public static String key(long eventId, long seatId) {
        return SeatKeys.key(eventId, seatId);
    }

    /** All-or-nothing. @return çakışan seatId'ler; boşsa hepsi holdId ile yazılmıştır. */
    @SuppressWarnings("unchecked")
    public List<Long> tryHold(long eventId, Collection<Long> seatIds, String holdId, Duration ttl) {
        List<String> conflicts = redis.execute(tryHoldScript, keys(eventId, seatIds), holdId,
                String.valueOf(ttl.toMillis()));
        return conflicts == null ? List.of() : conflicts.stream()
                .map(k -> Long.parseLong(k.substring(k.lastIndexOf(':') + 1))).toList();
    }

    /** @return TTL'i uzatılan (hâlâ holdId'ye ait) anahtar sayısı */
    public long confirmHold(long eventId, Collection<Long> seatIds, String holdId, Duration ttl) {
        return orZero(redis.execute(confirmHoldScript, keys(eventId, seatIds), holdId,
                String.valueOf(ttl.toMillis())));
    }

    /** Yalnızca değeri holdId olanları siler. @return silinen sayı */
    public long release(long eventId, Collection<Long> seatIds, String holdId) {
        return orZero(redis.execute(releaseScript, keys(eventId, seatIds), holdId));
    }

    public void markSold(long eventId, Collection<Long> seatIds) {
        redis.execute(markSoldScript, keys(eventId, seatIds));
    }

    /** Rebuild: PostgreSQL'deki gerçeği yazar (koşulsuz). ttl null ise süresiz. Pipeline ile tek gidiş-dönüş. */
    public void restoreHolds(List<RestoredHold> holds) {
        if (holds.isEmpty()) {
            return;
        }
        redis.executePipelined((org.springframework.data.redis.core.RedisCallback<Object>) connection -> {
            for (RestoredHold h : holds) {
                Expiration expiration = h.ttl() == null ? Expiration.persistent() : Expiration.milliseconds(h.ttl().toMillis());
                connection.stringCommands().set(h.key().getBytes(StandardCharsets.UTF_8),
                        h.holdId().getBytes(StandardCharsets.UTF_8), expiration, SetOption.UPSERT);
            }
            return null;
        });
    }

    public record RestoredHold(String key, String holdId, Duration ttl) {
    }

    /** Test ve rebuild doğrulaması için ham değer (yoksa null). */
    public String get(long eventId, long seatId) {
        return redis.opsForValue().get(key(eventId, seatId));
    }

    private static List<String> keys(long eventId, Collection<Long> seatIds) {
        return seatIds.stream().map(id -> key(eventId, id)).toList();
    }

    private static long orZero(Long value) {
        return value == null ? 0 : value;
    }

    private static <T> DefaultRedisScript<T> script(String path, Class<T> type) {
        DefaultRedisScript<T> s = new DefaultRedisScript<>();
        s.setLocation(new ClassPathResource(path));
        s.setResultType(type);
        return s;
    }
}
