package com.concertticketing.invoice;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.common.event.EventEnvelope;
import com.concertticketing.common.event.EventTypes;
import com.concertticketing.common.event.OrderPaidEvent;
import com.concertticketing.invoice.consumer.OrderEventsConsumer;
import com.concertticketing.invoice.service.InvoiceService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class InvoiceIT {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    static final AtomicLong ORDER_SEQ = new AtomicLong(1_000);

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void db(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @LocalServerPort
    int port;
    @Autowired
    InvoiceService service;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    JsonMapper mapper;

    OrderEventsConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new OrderEventsConsumer(service, mapper);
    }

    private String orderPaidJson(long orderId, int totalCents) {
        OrderPaidEvent event = new OrderPaidEvent(orderId, 1L, "u-" + orderId, "u@example.com", List.of(1L, 2L),
                totalCents, Instant.now());
        return mapper.writeValueAsString(EventEnvelope.of(mapper, EventTypes.ORDER_PAID, event, Instant.now()));
    }

    private int invoiceCount(long orderId) {
        return jdbc.queryForObject("select count(*) from invoices where order_id = ?", Integer.class, orderId);
    }

    @Test
    void sameMessageDeliveredTwiceYieldsOneInvoice() {
        long orderId = ORDER_SEQ.incrementAndGet();
        String message = orderPaidJson(orderId, 12_000);

        consumer.onMessage(message);
        consumer.onMessage(message);

        assertThat(invoiceCount(orderId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from processed_messages where consumer = 'invoice-service'",
                Integer.class)).isGreaterThanOrEqualTo(1);
    }

    @Test
    void sameOrderWithDifferentMessageIdsStillYieldsOneInvoice() {
        long orderId = ORDER_SEQ.incrementAndGet();

        consumer.onMessage(orderPaidJson(orderId, 5_000));
        consumer.onMessage(orderPaidJson(orderId, 5_000)); // yeniden üretilmiş olay: farklı eventId

        assertThat(invoiceCount(orderId)).isEqualTo(1);
    }

    @Test
    void otherEventTypesAreIgnored() {
        long orderId = ORDER_SEQ.incrementAndGet();
        String other = mapper.writeValueAsString(EventEnvelope.of(mapper, EventTypes.HOLD_EXPIRED,
                java.util.Map.of("orderId", orderId), Instant.now()));

        consumer.onMessage(other);

        assertThat(invoiceCount(orderId)).isZero();
    }

    @Test
    void invoiceNumbersAreIncreasingAndUnique() throws Exception {
        List<Long> orders = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            long orderId = ORDER_SEQ.incrementAndGet();
            orders.add(orderId);
            consumer.onMessage(orderPaidJson(orderId, 1_000 + i));
        }
        List<Long> sequential = jdbc.queryForList("select invoice_no from invoices where order_id in ("
                + ids(orders) + ") order by id", Long.class);
        assertThat(sequential).isSorted().doesNotHaveDuplicates().hasSize(10);

        // eşzamanlı üretimde de numaralar benzersiz
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch go = new CountDownLatch(1);
        List<Long> concurrent = new ArrayList<>();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            long orderId = ORDER_SEQ.incrementAndGet();
            concurrent.add(orderId);
            String message = orderPaidJson(orderId, 2_000);
            futures.add(pool.submit(() -> {
                go.await();
                consumer.onMessage(message);
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();
        List<Long> numbers = jdbc.queryForList("select invoice_no from invoices where order_id in ("
                + ids(concurrent) + ")", Long.class);
        assertThat(numbers).hasSize(40).doesNotHaveDuplicates();
    }

    @Test
    void invoiceIsReadableByOrderAndUnknownOrderIs404() throws Exception {
        long orderId = ORDER_SEQ.incrementAndGet();
        consumer.onMessage(orderPaidJson(orderId, 7_500));

        HttpResponse<String> found = get("/invoices/by-order/" + orderId);
        HttpResponse<String> missing = get("/invoices/by-order/999999999");

        assertThat(found.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(found.body()).at("/data/amountCents").asInt()).isEqualTo(7_500);
        assertThat(mapper.readTree(found.body()).at("/data/invoiceNo").asLong()).isPositive();
        assertThat(missing.statusCode()).isEqualTo(404);
    }

    private static String ids(List<Long> ids) {
        return ids.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
    }

    private HttpResponse<String> get(String path) throws Exception {
        return HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
