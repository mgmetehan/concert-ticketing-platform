package com.concertticketing.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.booking.support.AbstractIntegrationTest;
import com.concertticketing.booking.support.ApiClient;
import com.concertticketing.booking.support.TestDataFactory;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderPaymentCheckIT extends AbstractIntegrationTest {

    static final AtomicInteger CALLS = new AtomicInteger();
    static final AtomicInteger STATUS = new AtomicInteger(200);
    static final AtomicReference<String> TOKEN = new AtomicReference<>();
    static final HttpServer PAYMENT_STUB;

    static {
        try {
            PAYMENT_STUB = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        PAYMENT_STUB.createContext("/internal/payments/by-order/", ex -> {
            CALLS.incrementAndGet();
            TOKEN.set(ex.getRequestHeaders().getFirst("X-Internal-Token"));
            byte[] body = "{\"success\":true,\"data\":{\"status\":\"PENDING\"},\"error\":null}"
                    .getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(STATUS.get(), body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        PAYMENT_STUB.start();
    }

    @DynamicPropertySource
    static void paymentStub(DynamicPropertyRegistry registry) {
        registry.add("spring.cloud.discovery.client.simple.instances.payment-service[0].uri",
                () -> "http://127.0.0.1:" + PAYMENT_STUB.getAddress().getPort());
    }

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;

    ApiClient api;
    TestDataFactory data;
    long eventId;
    List<Long> seats;

    @BeforeEach
    void setUp() {
        api = new ApiClient(port);
        data = new TestDataFactory(jdbc);
        eventId = data.createEvent(6);
        seats = data.seatIds(eventId);
        CALLS.set(0);
        STATUS.set(200);
    }

    private long pendingOrder(String user, long seatId) {
        long orderId = api.hold(eventId, user, "k1", List.of(seatId)).orderId();
        api.send("POST", "/internal/orders/" + orderId + "/begin-payment", null, null, "{\"userId\":\"" + user + "\"}",
                BeginPaymentIT.TOKEN);
        return orderId;
    }

    @Test
    void pollingPendingOrderAsksPaymentServiceAtMostOncePerFiveSeconds() {
        String alice = "alice-" + eventId;
        long orderId = pendingOrder(alice, seats.get(0));

        assertThat(api.order(orderId, alice).status()).isEqualTo(200);
        assertThat(api.order(orderId, alice).status()).isEqualTo(200);
        assertThat(api.order(orderId, alice).data().path("status").asText()).isEqualTo("PAYMENT_PENDING");

        assertThat(CALLS.get()).isEqualTo(1);
        assertThat(TOKEN.get()).isEqualTo(BeginPaymentIT.TOKEN);
    }

    @Test
    void heldOrderIsNeverChecked() {
        String bob = "bob-" + eventId;
        long orderId = api.hold(eventId, bob, "k1", List.of(seats.get(1))).orderId();

        api.order(orderId, bob);

        assertThat(CALLS.get()).isZero();
    }

    @Test
    void paymentServiceFailureDoesNotBreakOrderRead() {
        STATUS.set(500);
        String carol = "carol-" + eventId;
        long orderId = pendingOrder(carol, seats.get(2));

        ApiClient.Resp res = api.order(orderId, carol);

        assertThat(res.status()).isEqualTo(200);
        assertThat(res.data().path("status").asText()).isEqualTo("PAYMENT_PENDING");
    }
}
