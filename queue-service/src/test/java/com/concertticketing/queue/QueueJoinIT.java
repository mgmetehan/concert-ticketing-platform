package com.concertticketing.queue;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.queue.repository.RedisQueueRepository;
import com.concertticketing.queue.support.AbstractQueueIT;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class QueueJoinIT extends AbstractQueueIT {

    private List<String> queueOrder() {
        Set<String> members = redis.opsForZSet().range(RedisQueueRepository.queueKey(eventId), 0, -1);
        return new ArrayList<>(members);
    }

    @Test
    void joinBeforeSaleStartIs425() {
        clock.set(SALE_START.minusSeconds(5));

        Resp res = join("alice");

        assertThat(res.status()).isEqualTo(425);
        assertThat(redis.opsForZSet().zCard(RedisQueueRepository.queueKey(eventId))).isZero();
    }

    @Test
    void joinWithoutScheduledSaleIs425() {
        eventId = 9_999;

        assertThat(join("alice").status()).isEqualTo(425);
    }

    @Test
    void sameUserJoiningTwiceHasOneMember() {
        Resp first = join("alice");
        Double score = redis.opsForZSet().score(RedisQueueRepository.queueKey(eventId), "alice");
        Resp second = join("alice");

        assertThat(first.status()).isEqualTo(200);
        assertThat(second.status()).isEqualTo(200);
        assertThat(redis.opsForZSet().zCard(RedisQueueRepository.queueKey(eventId))).isEqualTo(1);
        assertThat(redis.opsForZSet().score(RedisQueueRepository.queueKey(eventId), "alice")).isEqualTo(score);
        assertThat(first.data().path("status").asText()).isEqualTo("LOTTERY");
        assertThat(first.queueToken()).isNotBlank();
    }

    @Test
    void lotteryWindowOrderDiffersFromArrivalOrder() {
        List<String> arrival = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            arrival.add(String.format("user-%02d", i));
            assertThat(join(arrival.get(i)).status()).isEqualTo(200);
        }

        List<String> queue = queueOrder();

        assertThat(queue).containsExactlyInAnyOrderElementsOf(arrival);
        assertThat(queue).isNotEqualTo(arrival);
        // aynı seed ile çekiliş tekrarlanabilir olmalı: lottery skorları pencere uzunluğunun altında
        queue.forEach(u -> assertThat(redis.opsForZSet().score(RedisQueueRepository.queueKey(eventId), u))
                .isLessThan(30_000.0));
    }

    @Test
    void joinsAfterWindowAreFifoAndBehindEveryLotteryMember() {
        join("early-1");
        join("early-2");
        clock.advance(Duration.ofSeconds(40)); // pencere (30 sn) kapandı

        join("late-c");
        join("late-a");
        join("late-b");
        join("early-1"); // zaten üye: sıra değişmez

        List<String> queue = queueOrder();
        assertThat(queue.subList(0, 2)).containsExactlyInAnyOrder("early-1", "early-2");
        assertThat(queue.subList(2, 5)).containsExactly("late-c", "late-a", "late-b");
    }

    @Test
    void missingUserHeaderIs401() {
        assertThat(send("POST", "/events/" + eventId + "/queue/join", null, null, null).status()).isEqualTo(401);
    }
}
