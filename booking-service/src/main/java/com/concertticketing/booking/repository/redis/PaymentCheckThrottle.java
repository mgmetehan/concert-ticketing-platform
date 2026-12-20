package com.concertticketing.booking.repository.redis;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

/** Order başına ödeme kontrolünü 5 sn'de en fazla bire düşürür (redis-inventory, {@code paycheck:{orderId}}). */
@Repository
public class PaymentCheckThrottle {

    static final Duration WINDOW = Duration.ofSeconds(5);

    private final StringRedisTemplate redis;

    public PaymentCheckThrottle(@Qualifier("inventoryRedisTemplate") StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** @return true ise bu çağrı pencerenin ilkidir ve kontrol yapılabilir */
    public boolean tryAcquire(long orderId) {
        return Boolean.TRUE.equals(redis.opsForValue().setIfAbsent("paycheck:" + orderId, "1", WINDOW));
    }
}
