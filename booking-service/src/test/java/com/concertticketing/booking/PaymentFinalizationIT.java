package com.concertticketing.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.booking.repository.redis.RedisSeatInventoryRepository;
import com.concertticketing.booking.service.PaymentFinalizationService;
import com.concertticketing.booking.support.AbstractIntegrationTest;
import com.concertticketing.booking.support.ApiClient;
import com.concertticketing.booking.support.TestDataFactory;
import com.concertticketing.common.event.EventEnvelope;
import com.concertticketing.common.event.EventTypes;
import com.concertticketing.common.event.PaymentFailedEvent;
import com.concertticketing.common.event.PaymentSucceededEvent;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PaymentFinalizationIT extends AbstractIntegrationTest {

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    PaymentFinalizationService finalization;
    @Autowired
    RedisSeatInventoryRepository inventory;
    @Autowired
    com.concertticketing.booking.service.HoldSweepService sweeper;
    @Autowired
    StringRedisTemplate inventoryRedisTemplate;
    @Autowired
    JsonMapper mapper;

    ApiClient api;
    TestDataFactory data;
    long eventId;
    List<Long> seats;

    @BeforeEach
    void setUp() {
        api = new ApiClient(port);
        data = new TestDataFactory(jdbc);
        eventId = data.createEvent(10);
        seats = data.seatIds(eventId);
    }

    /** Hold + begin-payment: order PAYMENT_PENDING. */
    private long pendingOrder(String user, List<Long> seatIds) {
        long orderId = api.hold(eventId, user, "k1", seatIds).orderId();
        assertThat(api.send("POST", "/internal/orders/" + orderId + "/begin-payment", null, null,
                "{\"userId\":\"" + user + "\"}", BeginPaymentIT.TOKEN).status()).isEqualTo(200);
        return orderId;
    }

    private EventEnvelope succeeded(long orderId) {
        return EventEnvelope.of(mapper, EventTypes.PAYMENT_SUCCEEDED,
                new PaymentSucceededEvent(orderId, orderId, "prov_" + orderId, 10_000), Instant.now());
    }

    private EventEnvelope failed(long orderId) {
        return EventEnvelope.of(mapper, EventTypes.PAYMENT_FAILED,
                new PaymentFailedEvent(orderId, orderId, "declined"), Instant.now());
    }

    private String orderStatus(long orderId) {
        return jdbc.queryForObject("select status from orders where id = ?", String.class, orderId);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    void successPaysOrderIssuesTicketsAndSellsSeats() {
        long orderId = pendingOrder("alice-" + eventId, seats.subList(0, 2));

        finalization.handle(succeeded(orderId));

        assertThat(orderStatus(orderId)).isEqualTo("PAID");
        assertThat(count("select count(*) from tickets where order_id = ?", orderId)).isEqualTo(2);
        assertThat(count("select count(distinct qr_code) from tickets where order_id = ?", orderId)).isEqualTo(2);
        assertThat(data.seatStatus(eventId, seats.get(0))).isEqualTo("SOLD");
        assertThat(data.seatStatus(eventId, seats.get(1))).isEqualTo("SOLD");
        assertThat(inventory.get(eventId, seats.get(0))).isEqualTo("SOLD");
        assertThat(inventoryRedisTemplate.getExpire(RedisSeatInventoryRepository.key(eventId, seats.get(0))))
                .isEqualTo(-1L);
        assertThat(count("select count(*) from outbox where event_type = 'OrderPaid' and aggregate_id = ?",
                String.valueOf(orderId))).isEqualTo(1);
    }

    @Test
    void sameMessageTwiceAndConcurrentlyYieldsOneTicketSet() throws Exception {
        long orderId = pendingOrder("bob-" + eventId, seats.subList(2, 5));
        EventEnvelope message = succeeded(orderId);

        finalization.handle(message);
        finalization.handle(message);
        // aynı sonuç farklı eventId ile (ikinci webhook) tekrar gelirse CAS no-op
        finalization.handle(succeeded(orderId));

        assertThat(count("select count(*) from tickets where order_id = ?", orderId)).isEqualTo(3);
        assertThat(count("select count(*) from outbox where event_type = 'OrderPaid' and aggregate_id = ?",
                String.valueOf(orderId))).isEqualTo(1);
        assertThat(count("select count(*) from outbox where event_type = 'RefundRequested' and aggregate_id = ?",
                String.valueOf(orderId))).isZero();
    }

    @Test
    void concurrentDeliveryOfOneMessageIssuesTicketsOnce() throws Exception {
        long orderId = pendingOrder("erin-" + eventId, seats.subList(5, 7));
        EventEnvelope message = succeeded(orderId);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> futures = java.util.stream.IntStream.range(0, 4).mapToObj(i -> pool.submit(() -> {
            go.await();
            finalization.handle(message);
            return null;
        })).collect(java.util.stream.Collectors.toList());
        go.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        assertThat(count("select count(*) from tickets where order_id = ?", orderId)).isEqualTo(2);
    }

    @Test
    void successForExpiredOrderRequestsRefundAndDoesNotSellSeats() {
        String carol = "carol-" + eventId;
        long orderId = api.hold(eventId, carol, "k1", List.of(seats.get(7))).orderId();
        jdbc.update("update orders set hold_expires_at = now() - interval '1 minute' where id = ?", orderId);
        jdbc.update("update event_seats set hold_expires_at = now() - interval '1 minute' where order_id = ?", orderId);
        assertThat(api.send("POST", "/internal/orders/" + orderId + "/begin-payment", null, null,
                "{\"userId\":\"" + carol + "\"}", BeginPaymentIT.TOKEN).status()).isEqualTo(410);
        sweeper.sweepExpiredHolds();
        assertThat(orderStatus(orderId)).isEqualTo("EXPIRED");

        finalization.handle(succeeded(orderId));

        assertThat(orderStatus(orderId)).isEqualTo("EXPIRED");
        assertThat(data.seatStatus(eventId, seats.get(7))).isEqualTo("AVAILABLE");
        assertThat(count("select count(*) from tickets where order_id = ?", orderId)).isZero();
        assertThat(count("select count(*) from outbox where event_type = 'RefundRequested' and aggregate_id = ?",
                String.valueOf(orderId))).isEqualTo(1);
    }

    @Test
    void failedPaymentWithTimeLeftReturnsOrderToHeldWithOriginalDeadline() {
        String dave = "dave-" + eventId;
        long orderId = pendingOrder(dave, List.of(seats.get(8)));

        finalization.handle(failed(orderId));

        assertThat(orderStatus(orderId)).isEqualTo("HELD");
        assertThat(count("""
                select count(*) from event_seats es join orders o on o.id = es.order_id
                 where o.id = ? and es.hold_expires_at = o.hold_expires_at and es.status = 'HELD'""", orderId))
                .isEqualTo(1);
        Long ttl = inventoryRedisTemplate.getExpire(RedisSeatInventoryRepository.key(eventId, seats.get(8)));
        assertThat(ttl).isBetween(1L, 700L);
        // yeniden ödeme denenebilir
        assertThat(api.send("POST", "/internal/orders/" + orderId + "/begin-payment", null, null,
                "{\"userId\":\"" + dave + "\"}", BeginPaymentIT.TOKEN).status()).isEqualTo(200);
    }

    @Test
    void failedPaymentAfterDeadlineExpiresOrderAndFreesSeats() {
        String frank = "frank-" + eventId;
        long orderId = pendingOrder(frank, List.of(seats.get(9)));
        jdbc.update("update orders set hold_expires_at = now() - interval '1 minute' where id = ?", orderId);

        finalization.handle(failed(orderId));

        assertThat(orderStatus(orderId)).isEqualTo("EXPIRED");
        assertThat(data.seatStatus(eventId, seats.get(9))).isEqualTo("AVAILABLE");
        assertThat(inventory.get(eventId, seats.get(9))).isNull();
        assertThat(count("select count(*) from outbox where event_type = 'HoldExpired' and aggregate_id = ?",
                String.valueOf(orderId))).isEqualTo(1);
    }

    private int soldOutEvents() {
        return jdbc.queryForObject("select count(*) from outbox where event_type = 'EventSoldOut' "
                + "and aggregate_id = ?", Integer.class, String.valueOf(eventId));
    }

    @Test
    void lastSoldSeatAnnouncesSoldOutButEarlierOnesDoNot() {
        // 10 koltuklu etkinlik: ilk 9 koltuk 3 order'da satılır, sonuncusu en son
        for (int i = 0; i < 3; i++) {
            long orderId = pendingOrder("u" + i + "-" + eventId, seats.subList(i * 3, i * 3 + 3));
            finalization.handle(succeeded(orderId));
        }
        assertThat(soldOutEvents()).isZero();

        long last = pendingOrder("last-" + eventId, seats.subList(9, 10));
        finalization.handle(succeeded(last));

        assertThat(soldOutEvents()).isEqualTo(1);
    }

    @Test
    void heldSeatsKeepTheEventOnSale() {
        pendingOrder("held-" + eventId, seats.subList(0, 1)); // ödenmedi: HELD/PAYMENT_PENDING kalır
        long paid = pendingOrder("paid-" + eventId, seats.subList(1, 2));
        finalization.handle(succeeded(paid));

        assertThat(soldOutEvents()).isZero();
    }
}
