package com.concertticketing.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.booking.repository.redis.RedisSeatInventoryRepository;
import com.concertticketing.booking.support.AbstractIntegrationTest;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;

class RedisSeatInventoryIT extends AbstractIntegrationTest {

    static final long EVENT = 1L;
    static final Duration TTL = Duration.ofSeconds(30);

    @Autowired
    RedisSeatInventoryRepository inventory;
    @Autowired
    @Qualifier("inventoryRedisTemplate")
    StringRedisTemplate redis;

    @BeforeEach
    void flush() {
        redis.execute((org.springframework.data.redis.core.RedisCallback<Object>) c -> {
            c.serverCommands().flushAll();
            return null;
        });
    }

    @Test
    void conflictOnOneOfFourSeatsWritesNone() {
        assertThat(inventory.tryHold(EVENT, List.of(3L), "other", TTL)).isEmpty();

        List<Long> conflicts = inventory.tryHold(EVENT, List.of(1L, 2L, 3L, 4L), "mine", TTL);

        assertThat(conflicts).containsExactly(3L);
        assertThat(inventory.get(EVENT, 1)).isNull();
        assertThat(inventory.get(EVENT, 2)).isNull();
        assertThat(inventory.get(EVENT, 4)).isNull();
        assertThat(inventory.get(EVENT, 3)).isEqualTo("other");
    }

    @Test
    void sameHoldIdRetryIsOkAndKeepsConfirmedTtl() {
        assertThat(inventory.tryHold(EVENT, List.of(1L, 2L), "h1", Duration.ofSeconds(30))).isEmpty();
        assertThat(inventory.confirmHold(EVENT, List.of(1L, 2L), "h1", Duration.ofSeconds(605))).isEqualTo(2);

        assertThat(inventory.tryHold(EVENT, List.of(1L, 2L), "h1", Duration.ofSeconds(30))).isEmpty();

        Long pttl = redis.getExpire(RedisSeatInventoryRepository.key(EVENT, 1), java.util.concurrent.TimeUnit.MILLISECONDS);
        assertThat(pttl).isGreaterThan(Duration.ofSeconds(600).toMillis());
    }

    @Test
    void releaseOnlyWorksForOwner() {
        inventory.tryHold(EVENT, List.of(1L), "owner", TTL);

        assertThat(inventory.release(EVENT, List.of(1L), "intruder")).isZero();
        assertThat(inventory.get(EVENT, 1)).isEqualTo("owner");

        assertThat(inventory.release(EVENT, List.of(1L), "owner")).isEqualTo(1);
        assertThat(inventory.get(EVENT, 1)).isNull();
    }

    @Test
    void ttlIsSetWithMillisecondPrecision() {
        inventory.tryHold(EVENT, List.of(1L), "h", Duration.ofMillis(1500));

        Long pttl = redis.getExpire(RedisSeatInventoryRepository.key(EVENT, 1), java.util.concurrent.TimeUnit.MILLISECONDS);
        assertThat(pttl).isBetween(1000L, 1500L);
        assertThat(pttl % 1000).isNotZero(); // saniyeye yuvarlanmamış
    }

    @Test
    void soldSeatsHaveNoTtlAndBlockHolds() {
        inventory.markSold(EVENT, List.of(5L));

        assertThat(inventory.get(EVENT, 5)).isEqualTo(RedisSeatInventoryRepository.SOLD);
        assertThat(redis.getExpire(RedisSeatInventoryRepository.key(EVENT, 5))).isEqualTo(-1L);
        assertThat(inventory.tryHold(EVENT, List.of(5L), "h", TTL)).containsExactly(5L);
    }

    @Test
    void exactlyOneOfTwoHundredThreadsWinsTheSameSeat() throws Exception {
        int threads = 200;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger winners = new AtomicInteger();
        List<Future<?>> futures = new java.util.ArrayList<>();
        for (int i = 0; i < threads; i++) {
            String holdId = "hold-" + i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                if (inventory.tryHold(EVENT, List.of(42L), holdId, TTL).isEmpty()) {
                    winners.incrementAndGet();
                }
                return null;
            }));
        }
        ready.await();
        go.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        assertThat(winners.get()).isEqualTo(1);
    }
}
