package com.concertticketing.queue;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.common.event.EventEnvelope;
import com.concertticketing.common.event.EventTypes;
import com.concertticketing.common.event.HoldExpiredEvent;
import com.concertticketing.common.exception.UnauthorizedException;
import com.concertticketing.common.security.TokenSigner;
import com.concertticketing.queue.admission.AdmissionService;
import com.concertticketing.queue.consumer.OrderEventsConsumer;
import com.concertticketing.queue.dto.QueueStatus;
import com.concertticketing.queue.dto.QueueTicketDto;
import com.concertticketing.queue.repository.RedisQueueRepository;
import com.concertticketing.queue.service.QueueService;
import com.concertticketing.queue.support.AbstractQueueIT;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.json.JsonMapper;

@TestPropertySource(properties = "app.queue.served-cache-ms=0")
class AdmissionIT extends AbstractQueueIT {

    static final int CAP = 50;

    @Autowired
    AdmissionService admission;
    @Autowired
    QueueService queue;
    @Autowired
    TokenSigner signer;
    @Autowired
    JsonMapper mapper;
    @Autowired
    RedisQueueRepository repository;
    @Autowired
    io.micrometer.core.instrument.MeterRegistry meters;

    private long served() {
        String v = redis.opsForValue().get(RedisQueueRepository.servedKey(eventId));
        return v == null ? 0 : Long.parseLong(v);
    }

    private long active() {
        return redis.opsForZSet().zCard(RedisQueueRepository.activeKey(eventId));
    }

    /** Pencere dışında FIFO katılım; her kullanıcının join token'ı döner (arrival sırası = rank sırası). */
    private Map<String, String> joinMany(int n) {
        clock.set(SALE_START.plusSeconds(40));
        Map<String, String> tokens = new HashMap<>();
        for (int i = 0; i < n; i++) {
            String user = String.format("u%04d", i);
            tokens.put(user, queue.join(eventId, user).getQueueToken());
        }
        return tokens;
    }

    @Test
    void activeNeverExceedsCapWhileThousandUsersPoll() {
        int users = 1_000;
        Map<String, String> tokens = joinMany(users);
        List<String> order = tokens.keySet().stream().sorted().toList();
        List<String> admitted = new ArrayList<>();
        long maxActive = 0;

        for (int round = 0; round < 40; round++) {
            admission.advanceAll();
            List<String> waiting = order.stream().filter(u -> !admitted.contains(u)).limit(300).toList();
            for (String user : waiting) {
                QueueTicketDto res = queue.status(eventId, user, tokens.get(user));
                tokens.put(user, res.getQueueToken());
                if (res.getStatus() == QueueStatus.ADMITTED) {
                    admitted.add(user);
                    assertThat(res.getAccessToken()).isNotBlank();
                }
                maxActive = Math.max(maxActive, active());
            }
            // satın alma/süre dolumu olayları gibi her turda ilk 10 aktif kullanıcı serbest kalır
            admitted.stream().limit(10 * (round + 1)).forEach(u -> admission.release(eventId, u));
            maxActive = Math.max(maxActive, active());
        }

        assertThat(maxActive).isLessThanOrEqualTo(CAP);
        assertThat(admitted.size()).isGreaterThan(CAP); // akış durmadı: serbest kalan slotlar yeniden dolduruldu
        // sıra korunur: kabul edilenler her zaman arrival sırasının ön ekidir
        assertThat(admitted).isEqualTo(order.subList(0, admitted.size()));
    }

    @Test
    void concurrentClaimsNeverBreachHardCap() throws Exception {
        long now = clock.millis();
        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger granted = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            String user = "racer-" + i;
            futures.add(pool.submit(() -> {
                go.await();
                if (repository.claim(eventId, user, now, now + 60_000, CAP) > 0) {
                    granted.incrementAndGet();
                }
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        assertThat(granted.get()).isEqualTo(CAP);
        assertThat(active()).isEqualTo(CAP);
    }

    @Test
    void pauseStopsServedAndResumeContinues() {
        joinMany(30);

        admission.advanceAll();
        long before = served();
        assertThat(before).isEqualTo(20); // adım = 20

        admission.pause(eventId);
        admission.advanceAll();
        admission.advanceAll();
        assertThat(served()).isEqualTo(before);

        admission.resume(eventId);
        admission.advanceAll();
        assertThat(served()).isEqualTo(30); // kuyrukta çağrılacak 10 kişi kaldı
    }

    @Test
    void servedAndActiveGaugesFollowTheController() {
        Map<String, String> tokens = joinMany(30);
        admission.advanceAll();
        queue.status(eventId, "u0000", tokens.get("u0000")); // 1 aktif oturum

        admission.advanceAll();

        assertThat(meters.get("queue.served").tag("event", String.valueOf(eventId)).gauge().value()).isEqualTo(30);
        assertThat(meters.get("queue.active.sessions").tag("event", String.valueOf(eventId)).gauge().value())
                .isEqualTo(1);
        assertThat(meters.get("queue.poll").timer().count()).isPositive();
    }

    @Test
    void servedNeverRunsAheadOfQueue() {
        joinMany(5);
        for (int i = 0; i < 5; i++) {
            admission.advanceAll();
        }
        assertThat(served()).isEqualTo(5);
    }

    @Test
    void ghostLosesTurnAndIsRequeuedAtTheEnd() {
        Map<String, String> tokens = joinMany(100);
        String ghost = "u0000";
        String token = queue.status(eventId, ghost, tokens.get(ghost)).getQueueToken();
        // served, claim hakkını (adım 20 x 2 sn = 40 pozisyon) aşacak kadar ilerlemiş, kullanıcı hiç gelmemiş
        redis.opsForValue().set(RedisQueueRepository.servedKey(eventId), "60");

        QueueTicketDto res = queue.status(eventId, ghost, token);

        assertThat(res.getStatus()).isEqualTo(QueueStatus.WAITING);
        assertThat(res.getAccessToken()).isNull();
        assertThat(redis.opsForZSet().rank(RedisQueueRepository.queueKey(eventId), ghost)).isEqualTo(99L);
        assertThat(res.getPosition()).isEqualTo(100 - 60);
        assertThat(active()).isZero();
        // sırada hâlâ hakkı olan biri ise normal alır
        assertThat(queue.status(eventId, "u0030", tokens.get("u0030")).getStatus()).isEqualTo(QueueStatus.ADMITTED);
    }

    @Test
    void accessTokenCarriesUserEventAndFifteenMinutes() {
        Map<String, String> tokens = joinMany(3);
        admission.advanceAll();

        QueueTicketDto res = queue.status(eventId, "u0000", tokens.get("u0000"));

        Map<String, Object> claims = signer.verify(res.getAccessToken());
        assertThat(claims).containsEntry("sub", "u0000").containsEntry("typ", "access");
        assertThat(((Number) claims.get("eid")).longValue()).isEqualTo(eventId);
        long ttl = ((Number) claims.get("exp")).longValue() - clock.instant().getEpochSecond();
        assertThat(ttl).isBetween(14L * 60, 15L * 60);
        // tekrar poll aynı oturumu verir, ikinci slot harcamaz
        queue.status(eventId, "u0000", res.getQueueToken());
        assertThat(active()).isEqualTo(1);
        // süre dolunca token reddedilir
        clock.advance(Duration.ofMinutes(16));
        org.junit.jupiter.api.Assertions.assertThrows(UnauthorizedException.class,
                () -> signer.verify(res.getAccessToken()));
    }

    @Test
    void orderEventsReleaseTheActiveSlot() {
        Map<String, String> tokens = joinMany(2);
        admission.advanceAll();
        queue.status(eventId, "u0000", tokens.get("u0000"));
        assertThat(active()).isEqualTo(1);
        OrderEventsConsumer consumer = new OrderEventsConsumer(admission, mapper);
        EventEnvelope envelope = EventEnvelope.of(mapper, EventTypes.HOLD_EXPIRED,
                new HoldExpiredEvent(1L, eventId, "u0000", List.of(1L)), Instant.now());

        consumer.onMessage(mapper.writeValueAsString(envelope));

        assertThat(active()).isZero();
    }

    @Test
    void redisDownFailsClosedAndServedDoesNotAdvance() {
        Map<String, String> tokens = joinMany(10);
        admission.advanceAll();
        long before = served();
        String containerId = REDIS.getContainerId();
        REDIS.getDockerClient().pauseContainerCmd(containerId).exec();
        try {
            // rank'ı dondurulmamış kullanıcı ZRANK için Redis'e muhtaç: 503
            assertThat(status("u0005", tokens.get("u0005")).status()).isEqualTo(503);
            org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class, () -> admission.advanceAll());
        } finally {
            REDIS.getDockerClient().unpauseContainerCmd(containerId).exec();
        }
        assertThat(served()).isEqualTo(before);
        assertThat(status("u0005", tokens.get("u0005")).status()).isEqualTo(200);
    }
}
