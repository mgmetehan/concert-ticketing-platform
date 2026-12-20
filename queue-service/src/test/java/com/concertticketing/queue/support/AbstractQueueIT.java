package com.concertticketing.queue.support;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.Random;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Gerçek redis-queue (Testcontainers) ve elle kontrol edilen saat/rastgelelik. Her test kendi etkinliğini kullanır. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(AbstractQueueIT.TestBeans.class)
public abstract class AbstractQueueIT {

    protected static final String INTERNAL_TOKEN = "test-internal-token";
    protected static final Instant SALE_START = Instant.parse("2030-01-01T20:00:00Z");
    protected static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

    static {
        REDIS.start();
    }

    @TestConfiguration
    static class TestBeans {
        @Bean
        @Primary
        TestClock testClock() {
            return new TestClock();
        }

        @Bean
        @Primary
        RandomGenerator seededRandom() {
            return new Random(42);
        }
    }

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry registry) {
        registry.add("infra.redis-queue.host", REDIS::getHost);
        registry.add("infra.redis-queue.port", () -> REDIS.getMappedPort(6379));
    }

    @LocalServerPort
    protected int port;
    @Autowired
    protected StringRedisTemplate redis;
    @Autowired
    protected TestClock clock;

    private static long eventSeq = 100;
    protected long eventId;
    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper mapper = JsonMapper.builder().build();

    public record Resp(int status, JsonNode body) {
        public JsonNode data() {
            return body.path("data");
        }

        public String queueToken() {
            return data().path("queueToken").asText();
        }
    }

    @BeforeEach
    void newEvent() {
        synchronized (AbstractQueueIT.class) {
            eventId = ++eventSeq;
        }
        clock.set(SALE_START.plusSeconds(1));
        scheduleSale(eventId, SALE_START);
    }

    protected void scheduleSale(long event, Instant at) {
        send("POST", "/internal/admin/queue/" + event + "/sale-start?at=" + at, null, null, INTERNAL_TOKEN);
    }

    protected Resp join(String user) {
        return send("POST", "/events/" + eventId + "/queue/join", user, null, null);
    }

    protected Resp status(String user, String queueToken) {
        return send("GET", "/events/" + eventId + "/queue/status", user, queueToken, null);
    }

    protected Resp send(String method, String path, String userId, String queueToken, String internalToken) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .method(method, HttpRequest.BodyPublishers.noBody());
            if (userId != null) {
                b.header("X-User-Id", userId);
            }
            if (queueToken != null) {
                b.header("X-Queue-Token", queueToken);
            }
            if (internalToken != null) {
                b.header("X-Internal-Token", internalToken);
            }
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            return new Resp(r.statusCode(), r.body().isBlank() ? mapper.createObjectNode() : mapper.readTree(r.body()));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
