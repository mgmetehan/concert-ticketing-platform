package com.concertticketing.queue;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.concertticketing.queue.repository.RedisQueueRepository;
import com.concertticketing.queue.support.AbstractQueueIT;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class QueueStatusIT extends AbstractQueueIT {

    private long totalCommands() {
        String info = redis.execute((org.springframework.data.redis.core.RedisCallback<String>) c ->
                c.serverCommands().info("stats").getProperty("total_commands_processed"));
        return Long.parseLong(info);
    }

    @Test
    void soldOutFlagTurnsEveryPollIntoSoldOutWithoutAccessToken() {
        String token = join("alice").queueToken();
        clock.advance(Duration.ofSeconds(40));
        assertThat(status("alice", token).data().path("status").asText()).isEqualTo("WAITING");

        redis.opsForValue().set(RedisQueueRepository.soldOutKey(eventId), "1"); // booking'in EventSoldOut'u sonrası

        await().atMost(Duration.ofSeconds(6)).untilAsserted(() -> {
            Resp res = status("alice", token);
            assertThat(res.status()).isEqualTo(200);
            assertThat(res.data().path("status").asText()).isEqualTo("SOLD_OUT");
            assertThat(res.data().path("accessToken").isNull()).isTrue();
        });
    }

    @Test
    void duringLotteryWindowStatusIsLotteryWithoutRank() {
        Resp joined = join("alice");

        Resp res = status("alice", joined.queueToken());

        assertThat(res.status()).isEqualTo(200);
        assertThat(res.data().path("status").asText()).isEqualTo("LOTTERY");
        assertThat(res.data().path("retryAfterSeconds").asInt()).isPositive();
        assertThat(res.data().path("position").isNull()).isTrue();
    }

    @Test
    void firstPollAfterWindowFreezesRankAndLaterPollsNeedNoRedis() {
        String[] users = new String[10];
        String[] tokens = new String[10];
        for (int i = 0; i < 10; i++) {
            users[i] = "user-" + i;
            tokens[i] = join(users[i]).queueToken();
        }
        clock.advance(Duration.ofSeconds(40));

        Resp first = status(users[0], tokens[0]);
        long rank1 = redis.opsForZSet().rank(RedisQueueRepository.queueKey(eventId), users[0]) + 1;
        assertThat(first.data().path("status").asText()).isEqualTo("WAITING");
        assertThat(first.data().path("position").asLong()).isEqualTo(rank1);
        assertThat(first.queueToken()).isNotEqualTo(tokens[0]); // rank gömülü yeni token
        String frozen = first.queueToken();

        status(users[0], frozen); // served cache'i ısıt
        long before = totalCommands();
        for (int i = 0; i < 20; i++) {
            assertThat(status(users[0], frozen).data().path("position").asLong()).isEqualTo(rank1);
        }
        long after = totalCommands();

        assertThat(after - before).as("poll başına Redis komutu").isLessThanOrEqualTo(1); // yalnızca INFO'nun kendisi
    }

    @Test
    void positionFollowsServedCounter() {
        for (int i = 0; i < 5; i++) {
            join("user-" + i);
        }
        clock.advance(Duration.ofSeconds(40));
        String last = queueLast();
        String token = status(last, tokenOf(last)).queueToken();
        assertThat(status(last, token).data().path("position").asLong()).isEqualTo(5);

        redis.opsForValue().set(RedisQueueRepository.servedKey(eventId), "3");

        await().atMost(Duration.ofSeconds(6)).untilAsserted(() ->
                assertThat(status(last, token).data().path("position").asLong()).isEqualTo(2));
        redis.opsForValue().set(RedisQueueRepository.servedKey(eventId), "5");
        await().atMost(Duration.ofSeconds(6)).untilAsserted(() ->
                assertThat(status(last, token).data().path("status").asText()).isEqualTo("ADMITTED"));
    }

    @Test
    void invalidTokensAreRejected() {
        String alice = "alice";
        String token = join(alice).queueToken();
        clock.advance(Duration.ofSeconds(40));

        assertThat(status(alice, null).status()).isEqualTo(401);
        assertThat(status(alice, token + "x").status()).isEqualTo(401);
        assertThat(status("mallory", token).status()).isEqualTo(401); // başkasının token'ı
        redis.delete(RedisQueueRepository.queueKey(eventId));
        assertThat(status(alice, token).status()).isEqualTo(404); // kuyruktan düşmüş: yeniden join
    }

    private String queueLast() {
        var members = redis.opsForZSet().range(RedisQueueRepository.queueKey(eventId), -1, -1);
        return members.iterator().next();
    }

    private final java.util.Map<String, String> joinTokens = new java.util.HashMap<>();

    private String tokenOf(String user) {
        return joinTokens.computeIfAbsent(user, u -> join(u).queueToken());
    }
}
