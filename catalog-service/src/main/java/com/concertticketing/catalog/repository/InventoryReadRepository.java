package com.concertticketing.catalog.repository;

import com.concertticketing.common.util.SeatKeys;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

/** redis-inventory'den toplu okuma: batch'ler tek pipeline'da MGET. */
@Repository
public class InventoryReadRepository {

    static final int BATCH = 10_000;

    private final StringRedisTemplate redis;

    public InventoryReadRepository(@Qualifier("inventoryRedisTemplate") StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** @return seatIds ile aynı sırada Redis değerleri (anahtar yoksa null) */
    @SuppressWarnings("unchecked")
    public List<String> readSeatValues(long eventId, long[] seatIds) {
        List<byte[][]> batches = new ArrayList<>();
        for (int from = 0; from < seatIds.length; from += BATCH) {
            int to = Math.min(seatIds.length, from + BATCH);
            byte[][] keys = new byte[to - from][];
            for (int i = from; i < to; i++) {
                keys[i - from] = SeatKeys.key(eventId, seatIds[i]).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            }
            batches.add(keys);
        }
        List<Object> results = redis.executePipelined((RedisCallback<Object>) connection -> {
            for (byte[][] keys : batches) {
                connection.stringCommands().mGet(keys);
            }
            return null;
        });
        List<String> values = new ArrayList<>(seatIds.length);
        for (Object batch : results) {
            for (Object v : (List<Object>) batch) {
                values.add(v == null ? null : (v instanceof byte[] b ? new String(b, java.nio.charset.StandardCharsets.UTF_8)
                        : v.toString()));
            }
        }
        return values;
    }
}
