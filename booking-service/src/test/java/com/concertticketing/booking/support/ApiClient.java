package com.concertticketing.booking.support;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** IT'lerde gerçek HTTP ile booking-service'i çağıran ince istemci. */
public class ApiClient {

    public record Resp(int status, JsonNode body) {
        public JsonNode data() {
            return body.path("data");
        }

        public long orderId() {
            return data().path("orderId").asLong();
        }
    }

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final String base;

    public ApiClient(int port) {
        this.base = "http://localhost:" + port;
    }

    public Resp hold(long eventId, String userId, String idempotencyKey, List<Long> seatIds) {
        return send("POST", "/events/" + eventId + "/holds", userId, idempotencyKey,
                "{\"seatIds\":" + seatIds + "}");
    }

    public Resp release(long orderId, String userId) {
        return send("DELETE", "/orders/" + orderId + "/holds", userId, null, null);
    }

    public Resp order(long orderId, String userId) {
        return send("GET", "/orders/" + orderId, userId, null, null);
    }

    public Resp internalPost(String path, String token) {
        return send("POST", path, null, null, null, token);
    }

    public Resp send(String method, String path, String userId, String idempotencyKey, String json) {
        return send(method, path, userId, idempotencyKey, json, null);
    }

    public Resp send(String method, String path, String userId, String idempotencyKey, String json,
                     String internalToken) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                    .header("Content-Type", "application/json")
                    .method(method, json == null ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(json));
            if (userId != null) {
                b.header("X-User-Id", userId);
            }
            if (internalToken != null) {
                b.header("X-Internal-Token", internalToken);
            }
            if (idempotencyKey != null) {
                b.header("Idempotency-Key", idempotencyKey);
            }
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            return new Resp(r.statusCode(), r.body().isBlank() ? mapper.createObjectNode() : mapper.readTree(r.body()));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
