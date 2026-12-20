package com.concertticketing.reporting;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.common.event.EventEnvelope;
import com.concertticketing.common.event.EventTypes;
import com.concertticketing.common.event.OrderPaidEvent;
import com.concertticketing.reporting.consumer.OrderEventsConsumer;
import com.concertticketing.reporting.dto.SalesReportDto;
import com.concertticketing.reporting.service.ReportingService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class ReportingIT {

    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    static final AtomicLong EVENT_SEQ = new AtomicLong(100);
    static final Instant MINUTE = Instant.parse("2030-01-01T20:00:00Z");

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
    ReportingService service;
    @Autowired
    JsonMapper mapper;

    private String message(long eventId, long orderId, int seats, int totalCents, Instant paidAt) {
        List<Long> seatIds = new ArrayList<>();
        for (int i = 0; i < seats; i++) {
            seatIds.add(orderId * 10 + i);
        }
        OrderPaidEvent event = new OrderPaidEvent(orderId, eventId, "u-" + orderId, null, seatIds, totalCents, paidAt);
        return mapper.writeValueAsString(EventEnvelope.of(mapper, EventTypes.ORDER_PAID, event, paidAt));
    }

    @Test
    void duplicatesAndConcurrencyDoNotInflateTotals() throws Exception {
        long eventId = EVENT_SEQ.incrementAndGet();
        OrderEventsConsumer consumer = new OrderEventsConsumer(service, mapper);
        // 100 benzersiz olay (2 koltuk, 5.000 kuruş), 3 dakikaya yayılmış
        List<String> messages = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            messages.add(message(eventId, i + 1, 2, 5_000, MINUTE.plusSeconds((i % 3) * 60L + i % 7)));
        }
        // + 20 tekrar gönderim, hepsi karışık sırada ve eşzamanlı
        List<String> deliveries = new ArrayList<>(messages);
        deliveries.addAll(messages.subList(0, 20));
        Collections.shuffle(deliveries, new java.util.Random(7));

        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (String m : deliveries) {
            futures.add(pool.submit(() -> {
                go.await();
                consumer.onMessage(m);
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        SalesReportDto report = service.salesFor(eventId);
        assertThat(report.getOrdersCount()).isEqualTo(100);
        assertThat(report.getSeatsCount()).isEqualTo(200);
        assertThat(report.getRevenueCents()).isEqualTo(500_000);
        assertThat(report.getByMinute()).hasSize(3);
    }

    @Test
    void reportIsServedPerEventAndEmptyForUnknown() throws Exception {
        long eventId = EVENT_SEQ.incrementAndGet();
        new OrderEventsConsumer(service, mapper).onMessage(message(eventId, 1, 3, 9_000, MINUTE.plusSeconds(30)));

        HttpResponse<String> res = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/reports/sales?eventId=" + eventId)).build(),
                HttpResponse.BodyHandlers.ofString());
        HttpResponse<String> other = HttpClient.newHttpClient().send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/reports/sales?eventId=999999")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(res.body()).at("/data/revenueCents").asLong()).isEqualTo(9_000);
        assertThat(mapper.readTree(res.body()).at("/data/byMinute/0/minute").asText()).startsWith("2030-01-01T20:00");
        assertThat(mapper.readTree(other.body()).at("/data/ordersCount").asLong()).isZero();
    }
}
