package com.concertticketing.payment.support;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/** booking-service'in begin-payment ucunu taklit eder; order başına HTTP durumu ve tutar ayarlanır. */
public class StubBookingServer {

    private final HttpServer server;
    private final Map<Long, Integer> statusByOrder = new ConcurrentHashMap<>();
    private final Map<Long, Integer> totalByOrder = new ConcurrentHashMap<>();
    private final AtomicInteger calls = new AtomicInteger();

    public StubBookingServer(String expectedToken) {
        try {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        server.createContext("/internal/orders/", ex -> {
            calls.incrementAndGet();
            ex.getRequestBody().readAllBytes();
            long orderId = Long.parseLong(ex.getRequestURI().getPath().split("/")[3]);
            int status = !expectedToken.equals(ex.getRequestHeaders().getFirst("X-Internal-Token")) ? 401
                    : statusByOrder.getOrDefault(orderId, 200);
            String body = status == 200
                    ? "{\"success\":true,\"data\":{\"orderId\":" + orderId + ",\"totalCents\":"
                    + totalByOrder.getOrDefault(orderId, 10_000) + ",\"status\":\"PAYMENT_PENDING\"},\"error\":null}"
                    : "{\"success\":false,\"data\":null,\"error\":{\"code\":\"X\",\"message\":\"x\"}}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, bytes.length);
            ex.getResponseBody().write(bytes);
            ex.close();
        });
        server.start();
    }

    public String uri() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public void respondWith(long orderId, int httpStatus) {
        statusByOrder.put(orderId, httpStatus);
    }

    public void total(long orderId, int cents) {
        totalByOrder.put(orderId, cents);
    }

    public int calls() {
        return calls.get();
    }
}
