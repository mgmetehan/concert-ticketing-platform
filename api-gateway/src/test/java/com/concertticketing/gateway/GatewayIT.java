package com.concertticketing.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.concertticketing.common.security.TokenSigner;
import com.concertticketing.gateway.captcha.CaptchaVerifier;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles({"test", "local"})
class GatewayIT {

    static final String KEY = "test-signing-key-at-least-32-bytes-long";
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);
    static final JsonMapper MAPPER = JsonMapper.builder().build();
    static final java.util.concurrent.atomic.AtomicInteger HITS = new java.util.concurrent.atomic.AtomicInteger();
    static final HttpServer DOWNSTREAM = startDownstream();

    static {
        REDIS.start();
    }

    /** Her servis adının arkasındaki sahte hedef: aldığı yolu ve kimlik header'larını geri yansıtır. */
    static HttpServer startDownstream() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/", ex -> {
                HITS.incrementAndGet();
                String body = MAPPER.writeValueAsString(Map.of(
                        "path", ex.getRequestURI().getPath(),
                        "userId", String.valueOf(ex.getRequestHeaders().getFirst("X-User-Id")),
                        "internalToken", String.valueOf(ex.getRequestHeaders().getFirst("X-Internal-Token"))));
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(200, bytes.length);
                ex.getResponseBody().write(bytes);
                ex.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("app.security.token-signing-key", () -> KEY);
        r.add("infra.redis-queue.host", REDIS::getHost);
        r.add("infra.redis-queue.port", () -> REDIS.getMappedPort(6379));
        String uri = "http://localhost:" + DOWNSTREAM.getAddress().getPort();
        for (String svc : new String[]{"catalog", "queue", "booking", "payment"}) {
            r.add("spring.cloud.discovery.client.simple.instances." + svc + "-service[0].uri", () -> uri);
        }
        // küçük kovalar, yavaş dolum: testte beklemeden eşik aşılır
        r.add("app.gateway.rate-limit.user.capacity", () -> 5);
        r.add("app.gateway.rate-limit.user.refill-per-second", () -> 0.1);
        r.add("app.gateway.rate-limit.device.capacity", () -> 3);
        r.add("app.gateway.rate-limit.device.refill-per-second", () -> 0.1);
        r.add("app.gateway.rate-limit.ip.capacity", () -> 30);
        r.add("app.gateway.rate-limit.ip.refill-per-second", () -> 0.1);
    }

    @LocalServerPort
    int port;
    @Autowired
    TokenSigner signer;
    @MockitoBean
    CaptchaVerifier captcha;

    final HttpClient http = HttpClient.newHttpClient();

    record Resp(int status, JsonNode body, HttpResponse<String> raw) {
        String header(String name) {
            return raw.headers().firstValue(name).orElse(null);
        }
    }

    @BeforeEach
    void captchaStub() {
        when(captcha.verify(any())).thenReturn(false);
        when(captcha.verify("dev-pass")).thenReturn(true);
    }

    private static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    private String jwt(String user, boolean registered) {
        return signer.sign(Map.of("sub", user, "typ", "user", "reg", registered), Duration.ofMinutes(5));
    }

    private Resp call(String method, String path, String bearer, String... headers) {
        try {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .method(method, HttpRequest.BodyPublishers.noBody());
            if (bearer != null) {
                b.header("Authorization", "Bearer " + bearer);
            }
            for (int i = 0; i < headers.length; i += 2) {
                b.header(headers[i], headers[i + 1]);
            }
            HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString());
            return new Resp(r.statusCode(), r.body().isBlank() ? MAPPER.createObjectNode() : MAPPER.readTree(r.body()), r);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Her test kendi IP kovasını kullansın diye benzersiz X-Forwarded-For (header adı, değeri). */
    private static String[] ip() {
        return new String[]{"X-Forwarded-For", "10.1." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250)};
    }

    @Test
    void requestWithoutJwtIs401() {
        Resp res = call("GET", "/api/booking/orders/1", null, ip());

        assertThat(res.status()).isEqualTo(401);
        assertThat(res.body().at("/error/code").asText()).isEqualTo("UNAUTHORIZED");
    }

    @Test
    void forgedOrWrongTypeTokensAre401() {
        TokenSigner other = new TokenSigner(Map.of("k1", "another-key-another-key-another-key".getBytes(
                StandardCharsets.UTF_8)), "k1", Clock.systemUTC());
        String forged = other.sign(Map.of("sub", "x", "typ", "user", "reg", true), Duration.ofMinutes(5));
        String accessToken = signer.sign(Map.of("sub", "x", "eid", 1, "typ", "access"), Duration.ofMinutes(5));

        assertThat(call("GET", "/api/booking/orders/1", forged, ip()).status()).isEqualTo(401);
        assertThat(call("GET", "/api/booking/orders/1", accessToken, ip()).status()).isEqualTo(401);
        assertThat(call("GET", "/api/booking/orders/1", "garbage", ip()).status()).isEqualTo(401);
    }

    @Test
    void unregisteredAccountIs403() {
        Resp res = call("GET", "/api/booking/orders/1", jwt(unique("u"), false), ip());

        assertThat(res.status()).isEqualTo(403);
    }

    @Test
    void validJwtIsRoutedWithPrefixStrippedAndUserIdInjected() {
        String user = unique("alice");
        String[] ip = ip();

        Resp res = call("GET", "/api/booking/orders/42", jwt(user, true), "X-User-Id", "mallory",
                "X-Internal-Token", "stolen", ip[0], ip[1]);

        assertThat(res.status()).isEqualTo(200);
        assertThat(res.body().path("path").asText()).isEqualTo("/orders/42");
        assertThat(res.body().path("userId").asText()).isEqualTo(user); // sahte header ezildi
        assertThat(res.body().path("internalToken").asText()).isEqualTo("null"); // sızdırılmadı
    }

    @Test
    void everyRoutedServiceIsReachable() {
        String token = jwt(unique("bob"), true);

        for (String path : new String[]{"/api/queue/events/1/queue/status", "/api/payments/orders/1/payments",
                "/api/booking/orders/1"}) {
            assertThat(call("GET", path, token, ip()).status()).as(path).isEqualTo(200);
        }
    }

    @Test
    void internalPathsNeverPassTheGateway() {
        Resp res = call("POST", "/api/booking/internal/orders/1/begin-payment", jwt(unique("u"), true), ip());

        assertThat(res.status()).isEqualTo(404);
    }

    @Test
    void catalogReadsArePublicButCatalogWritesAreNot() {
        assertThat(call("GET", "/api/catalog/events/1/seatmap", null, ip()).status()).isEqualTo(200);
        assertThat(call("POST", "/api/catalog/events/1/seatmap", null, ip()).status()).isEqualTo(401);
    }

    @Test
    void userBucketReturns429WithRetryAfter() {
        String token = jwt(unique("spammer"), true);
        String[] ip = ip();

        for (int i = 0; i < 5; i++) {
            assertThat(call("GET", "/api/booking/orders/1", token, ip).status()).isEqualTo(200);
        }
        int hitsBefore = HITS.get();
        Resp limited = call("GET", "/api/booking/orders/1", token, ip);

        assertThat(limited.status()).isEqualTo(429);
        assertDownstreamNotCalled(hitsBefore); // reddedilen istek hedefe hiç gitmemeli
        assertThat(Long.parseLong(limited.header("Retry-After"))).isPositive();
        assertThat(limited.body().at("/error/code").asText()).isEqualTo("TOO_MANY_REQUESTS");
        // başka kullanıcı etkilenmez
        assertThat(call("GET", "/api/booking/orders/1", jwt(unique("calm"), true), ip).status()).isEqualTo(200);
    }

    @Test
    void deviceBucketLimitsAcrossAccounts() {
        String device = unique("device");
        String[] ip = ip();

        for (int i = 0; i < 3; i++) {
            assertThat(call("GET", "/api/booking/orders/1", jwt(unique("u"), true), "X-Device-Id", device, ip[0],
                    ip[1]).status()).isEqualTo(200);
        }
        Resp limited = call("GET", "/api/booking/orders/1", jwt(unique("u"), true), "X-Device-Id", device, ip[0], ip[1]);

        assertThat(limited.status()).isEqualTo(429);
        assertThat(limited.header("Retry-After")).isNotNull();
    }

    @Test
    void ipBucketLimitsAnonymousTrafficToo() {
        String[] ip = ip();

        int ok = 0;
        Resp last;
        do {
            last = call("GET", "/api/catalog/events/1", null, ip);
        } while (last.status() == 200 && ++ok < 100);

        assertThat(ok).isEqualTo(30);
        assertThat(last.status()).isEqualTo(429);
    }

    @Test
    void queueJoinNeedsACaptchaToken() {
        String token = jwt(unique("carol"), true);
        String path = "/api/queue/events/1/queue/join";

        assertThat(call("POST", path, token, ip()).status()).isEqualTo(403);
        assertThat(call("POST", path, token, "X-Captcha-Token", "wrong", ip()[0], ip()[1]).status()).isEqualTo(403);
        Resp ok = call("POST", path, token, "X-Captcha-Token", "dev-pass", ip()[0], ip()[1]);
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.body().path("path").asText()).isEqualTo("/events/1/queue/join");
        // yalnızca join captcha ister
        assertThat(call("GET", "/api/queue/events/1/queue/status", token, ip()).status()).isEqualTo(200);
    }

    @Test
    void captchaProviderOutageFailsSoft() {
        when(captcha.verify("boom")).thenThrow(new IllegalStateException("provider down"));
        String[] ip = ip();

        Resp res = call("POST", "/api/queue/events/1/queue/join", jwt(unique("dave"), true), "X-Captcha-Token", "boom",
                ip[0], ip[1]);

        assertThat(res.status()).isEqualTo(200);
    }

    @Test
    void devTokenEndpointIssuesWorkingTokensAndRejectsBadInput() {
        Resp issued = call("POST", "/api/auth/dev-token?userId=erin&registered=true", null, ip());
        assertThat(issued.status()).isEqualTo(200);
        String token = issued.body().at("/data/token").asText();
        assertThat(call("GET", "/api/booking/orders/1", token, ip()).body().path("userId").asText()).isEqualTo("erin");

        Resp noReg = call("POST", "/api/auth/dev-token?userId=frank&registered=false", null, ip());
        assertThat(call("GET", "/api/booking/orders/1", noReg.body().at("/data/token").asText(), ip()).status())
                .isEqualTo(403);
        assertThat(call("POST", "/api/auth/dev-token?userId=a%20b%0Ac", null, ip()).status()).isEqualTo(422);
        assertThat(call("POST", "/api/auth/dev-token", null, ip()).status()).isEqualTo(422);
    }

    @Test
    void redisQueueOutageFailsClosedWith503() {
        String token = jwt(unique("gina"), true);
        String id = REDIS.getContainerId();
        REDIS.getDockerClient().pauseContainerCmd(id).exec();
        try {
            int hitsBefore = HITS.get();
            Resp res = call("GET", "/api/booking/orders/1", token, ip());
            assertThat(res.status()).isEqualTo(503);
            assertThat(res.header("Retry-After")).isNotNull();
            assertDownstreamNotCalled(hitsBefore); // fail-closed: istek hedefe iletilmemeli
        } finally {
            REDIS.getDockerClient().unpauseContainerCmd(id).exec();
        }
        assertThat(call("GET", "/api/booking/orders/1", token, ip()).status()).isEqualTo(200);
    }

    private static void assertDownstreamNotCalled(int hitsBefore) {
        org.awaitility.Awaitility.await().during(java.time.Duration.ofMillis(500)).atMost(java.time.Duration.ofSeconds(3))
                .untilAsserted(() -> assertThat(HITS.get()).isEqualTo(hitsBefore));
    }
}
