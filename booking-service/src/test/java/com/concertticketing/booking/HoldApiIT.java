package com.concertticketing.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.booking.config.BookingProperties;
import com.concertticketing.booking.repository.redis.RedisSeatInventoryRepository;
import com.concertticketing.booking.support.AbstractIntegrationTest;
import com.concertticketing.booking.support.ApiClient;
import com.concertticketing.booking.support.TestDataFactory;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "app.hold.provisional-ttl-seconds=2")
class HoldApiIT extends AbstractIntegrationTest {

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    RedisSeatInventoryRepository inventory;
    @Autowired
    @Qualifier("inventoryRedisTemplate")
    StringRedisTemplate redis;
    @Autowired
    BookingProperties properties;

    ApiClient api;
    TestDataFactory data;
    long eventId;
    List<Long> seats;
    // (user_id, idempotency_key) global unique: kullanıcı adları etkinliğe özgü, testler birbirine karışmaz
    String alice;
    String bob;
    String mallory;

    @BeforeEach
    void setUp() {
        api = new ApiClient(port);
        data = new TestDataFactory(jdbc);
        eventId = data.createEvent(200);
        seats = data.seatIds(eventId);
        alice = "alice-" + eventId;
        bob = "bob-" + eventId;
        mallory = "mallory-" + eventId;
    }

    @Test
    void conflictOnOneSeatHoldsNoneOfTheOthers() {
        assertThat(api.hold(eventId, bob, "k-bob", List.of(seats.get(2))).status()).isEqualTo(201);

        ApiClient.Resp r = api.hold(eventId, alice, "k-alice", seats.subList(0, 4));

        assertThat(r.status()).isEqualTo(409);
        assertThat(r.body().at("/error/details/unavailableSeatIds/0").asLong()).isEqualTo(seats.get(2));
        for (int i : new int[]{0, 1, 3}) {
            assertThat(inventory.get(eventId, seats.get(i))).isNull();
            assertThat(data.seatStatus(eventId, seats.get(i))).isEqualTo("AVAILABLE");
        }
    }

    @Test
    void sameIdempotencyKeyReturnsSameOrder() {
        ApiClient.Resp first = api.hold(eventId, alice, "k1", seats.subList(0, 2));
        ApiClient.Resp second = api.hold(eventId, alice, "k1", seats.subList(0, 2));

        assertThat(first.status()).isEqualTo(201);
        assertThat(second.status()).isEqualTo(200);
        assertThat(second.orderId()).isEqualTo(first.orderId());
        assertThat(first.data().path("status").asString()).isEqualTo("HELD");
        assertThat(first.data().path("totalCents").asInt()).isEqualTo(10_000);
        assertThat(jdbc.queryForObject("select count(*) from orders where event_id = ?", Long.class, eventId))
                .isEqualTo(1);
    }

    @Test
    void successfulHoldExtendsRedisTtlBeyondTheHoldWindow() {
        api.hold(eventId, alice, "k1", List.of(seats.get(0)));

        Long ttlMs = redis.getExpire(RedisSeatInventoryRepository.key(eventId, seats.get(0)),
                java.util.concurrent.TimeUnit.MILLISECONDS);
        assertThat(ttlMs).isGreaterThan(Duration.ofSeconds(600).toMillis()).isLessThanOrEqualTo(605_000L);
    }

    @Test
    void postgresRejectionRollsRedisKeysBack() {
        // PostgreSQL'de başkasında tutulan koltuk, Redis'te ise kayıt yok (Redis kaybı simülasyonu)
        long other = data.createOrder(eventId, bob, "HELD", 1);
        jdbc.update("""
                update event_seats set status = 'HELD', order_id = ?, hold_expires_at = now() + interval '10 minutes'
                where event_id = ? and seat_id = ?""", other, eventId, seats.get(0));

        ApiClient.Resp r = api.hold(eventId, alice, "k1", List.of(seats.get(0), seats.get(1)));

        assertThat(r.status()).isEqualTo(409);
        assertThat(r.body().at("/error/details/unavailableSeatIds/0").asLong()).isEqualTo(seats.get(0));
        assertThat(inventory.get(eventId, seats.get(0))).isNull();
        assertThat(inventory.get(eventId, seats.get(1))).isNull();
        assertThat(data.seatStatus(eventId, seats.get(1))).isEqualTo("AVAILABLE");
        assertThat(jdbc.queryForObject("select count(*) from orders where user_id = ?", Long.class, alice)).isZero();
    }

    @Test
    void orphanedProvisionalKeyExpiresByItself() {
        // try_hold sonrası süreç çökerse: PostgreSQL hiç yazılmaz, yalnızca geçici TTL'li anahtar kalır
        Duration provisional = Duration.ofSeconds(properties.getHold().getProvisionalTtlSeconds());
        assertThat(provisional).isEqualTo(Duration.ofSeconds(2));
        inventory.tryHold(eventId, List.of(seats.get(5)), "ghost:key", provisional);
        assertThat(inventory.get(eventId, seats.get(5))).isEqualTo("ghost:key");

        Awaitility.await().atMost(Duration.ofSeconds(5))
                .untilAsserted(() -> assertThat(inventory.get(eventId, seats.get(5))).isNull());
    }

    @Test
    void invalidRequestsAreRejected() {
        assertThat(api.hold(eventId, alice, "k", seats.subList(0, 5)).status()).isEqualTo(422);
        assertThat(api.hold(eventId, alice, "k", List.of(seats.get(0), seats.get(0))).status()).isEqualTo(422);
        assertThat(api.hold(eventId, alice, null, List.of(seats.get(0))).status()).isEqualTo(422);
        assertThat(api.hold(eventId, alice, "k", List.of()).status()).isEqualTo(422);
        assertThat(api.hold(eventId, null, "k", List.of(seats.get(0))).status()).isEqualTo(401);
        assertThat(api.hold(eventId, alice, "k", List.of(999_999_999L)).status()).isEqualTo(422);
        assertThat(api.hold(-1, alice, "k", List.of(seats.get(0))).status()).isEqualTo(404);
    }

    @Test
    void secondActiveOrderForSameEventIsRejected() {
        assertThat(api.hold(eventId, alice, "k1", List.of(seats.get(0))).status()).isEqualTo(201);
        assertThat(api.hold(eventId, alice, "k2", List.of(seats.get(1))).status()).isEqualTo(409);
        assertThat(inventory.get(eventId, seats.get(1))).isNull();
    }

    @Test
    void releaseFreesSeatsAndWritesHoldReleased() {
        long orderId = api.hold(eventId, alice, "k1", seats.subList(0, 2)).orderId();

        ApiClient.Resp released = api.release(orderId, alice);

        assertThat(released.status()).isEqualTo(200);
        assertThat(released.data().path("status").asString()).isEqualTo("CANCELLED");
        assertThat(data.seatStatus(eventId, seats.get(0))).isEqualTo("AVAILABLE");
        assertThat(inventory.get(eventId, seats.get(0))).isNull();
        assertThat(jdbc.queryForObject(
                "select count(*) from outbox where event_type = 'HoldReleased' and aggregate_id = ?", Long.class,
                String.valueOf(orderId))).isEqualTo(1);
        assertThat(api.release(orderId, alice).status()).isEqualTo(200); // idempotent
        assertThat(api.release(orderId, mallory).status()).isEqualTo(404);
        assertThat(api.hold(eventId, alice, "k2", List.of(seats.get(0))).status()).isEqualTo(201);
    }

    @Test
    void releasingAnExpiredHoldIs410AndStillExpiresIt() {
        long orderId = api.hold(eventId, alice, "k1", List.of(seats.get(0))).orderId();
        expireInPlace(orderId);

        assertThat(api.release(orderId, alice).status()).isEqualTo(410);

        assertThat(api.order(orderId, alice).data().path("status").asString()).isEqualTo("EXPIRED");
        assertThat(data.seatStatus(eventId, seats.get(0))).isEqualTo("AVAILABLE");
    }

    @Test
    void staleHeldOrderDoesNotBlockANewHold() {
        long oldOrder = api.hold(eventId, alice, "k1", seats.subList(0, 2)).orderId();
        expireInPlace(oldOrder);

        ApiClient.Resp r = api.hold(eventId, alice, "k2", seats.subList(1, 3));

        assertThat(r.status()).isEqualTo(201);
        assertThat(jdbc.queryForObject("select status from orders where id = ?", String.class, oldOrder))
                .isEqualTo("EXPIRED");
        assertThat(data.seatStatus(eventId, seats.get(0))).isEqualTo("AVAILABLE");
        assertThat(data.seatOrder(eventId, seats.get(1))).isEqualTo(r.orderId());
        assertThat(jdbc.queryForObject(
                "select count(*) from outbox where event_type = 'HoldExpired' and aggregate_id = ?", Long.class,
                String.valueOf(oldOrder))).isEqualTo(1);
    }

    @Test
    void hundredUsersRacingOverTwoHundredSeatsNeverShareASeat() throws Exception {
        int users = 100;
        Random random = new Random(42);
        List<List<Long>> picks = new ArrayList<>();
        for (int i = 0; i < users; i++) {
            List<Long> shuffled = new ArrayList<>(seats);
            Collections.shuffle(shuffled, random);
            picks.add(shuffled.subList(0, 4));
        }
        ExecutorService pool = Executors.newFixedThreadPool(users);
        CountDownLatch ready = new CountDownLatch(users);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<ApiClient.Resp>> results = new ArrayList<>();
        for (int i = 0; i < users; i++) {
            String user = "user-" + eventId + "-" + i;
            List<Long> pick = picks.get(i);
            results.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                return api.hold(eventId, user, "key-" + user, pick);
            }));
        }
        ready.await();
        go.countDown();
        int created = 0;
        for (Future<ApiClient.Resp> f : results) {
            int status = f.get().status();
            assertThat(status).isIn(201, 409);
            if (status == 201) {
                created++;
            }
        }
        pool.shutdown();

        assertThat(created).isPositive();
        // PostgreSQL: bir koltuk en fazla bir order'da, HELD koltuk sayısı = 4 x başarılı order
        assertThat(jdbc.queryForObject("select count(*) from event_seats where event_id = ? and status = 'HELD'",
                Long.class, eventId)).isEqualTo(4L * created);
        assertThat(jdbc.queryForList("""
                select es.seat_id from event_seats es join orders o on o.id = es.order_id
                where es.event_id = ? and o.status <> 'HELD'""", Long.class, eventId)).isEmpty();
        assertThat(jdbc.queryForList("""
                select o.id from orders o left join event_seats es on es.order_id = o.id
                where o.event_id = ? and o.status = 'HELD' group by o.id having count(es.seat_id) <> 4""",
                Long.class, eventId)).isEmpty();
        // Redis: PostgreSQL ile birebir aynı koltuklar tutulu, yetim anahtar yok
        Set<String> redisKeys = new HashSet<>(redis.keys("seat:" + eventId + ":*"));
        Set<String> pgKeys = new HashSet<>();
        jdbc.queryForList("select seat_id from event_seats where event_id = ? and status = 'HELD'", Long.class, eventId)
                .forEach(id -> pgKeys.add(RedisSeatInventoryRepository.key(eventId, id)));
        assertThat(redisKeys).isEqualTo(pgKeys);
    }

    private void expireInPlace(long orderId) {
        jdbc.update("update orders set hold_expires_at = now() - interval '1 minute' where id = ?", orderId);
        jdbc.update("update event_seats set hold_expires_at = now() - interval '1 minute' where order_id = ?", orderId);
    }
}
