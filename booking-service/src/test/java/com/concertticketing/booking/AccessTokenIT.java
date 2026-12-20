package com.concertticketing.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.booking.support.AbstractIntegrationTest;
import com.concertticketing.booking.support.TestDataFactory;
import com.concertticketing.common.security.TokenSigner;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "app.security.access-token.enabled=true")
class AccessTokenIT extends AbstractIntegrationTest {

    static final byte[] KEY = "test-signing-key-at-least-32-bytes-long".getBytes(StandardCharsets.UTF_8);

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;

    final TokenSigner signer = new TokenSigner(Map.of("k1", KEY), "k1", Clock.systemUTC());
    long eventId;
    List<Long> seats;

    @BeforeEach
    void setUp() {
        TestDataFactory data = new TestDataFactory(jdbc);
        eventId = data.createEvent(6);
        seats = data.seatIds(eventId);
    }

    private String accessToken(String user, long event, Duration ttl) {
        return signer.sign(Map.of("sub", user, "eid", event, "typ", "access"), ttl);
    }

    private int hold(String user, String token, long seatId) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/events/" + eventId
                        + "/holds"))
                .header("Content-Type", "application/json").header("X-User-Id", user)
                .header("Idempotency-Key", "k-" + seatId)
                .POST(HttpRequest.BodyPublishers.ofString("{\"seatIds\":[" + seatId + "]}"));
        if (token != null) {
            b.header("X-Access-Token", token);
        }
        HttpResponse<String> r = HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
        return r.statusCode();
    }

    @Test
    void holdWithoutTokenIs401() throws Exception {
        assertThat(hold("alice-" + eventId, null, seats.get(0))).isEqualTo(401);
        assertThat(jdbc.queryForObject("select count(*) from orders where event_id = ?", Integer.class, eventId))
                .isZero();
    }

    @Test
    void validTokenAllowsHold() throws Exception {
        String user = "bob-" + eventId;
        assertThat(hold(user, accessToken(user, eventId, Duration.ofMinutes(15)), seats.get(1))).isEqualTo(201);
    }

    @Test
    void wrongUserWrongEventExpiredAndForgedTokensAreRejected() throws Exception {
        String user = "carol-" + eventId;
        assertThat(hold(user, accessToken("someone-else", eventId, Duration.ofMinutes(15)), seats.get(2)))
                .isEqualTo(401);
        assertThat(hold(user, accessToken(user, eventId + 1, Duration.ofMinutes(15)), seats.get(2))).isEqualTo(401);
        assertThat(hold(user, signer.sign(Map.of("sub", user, "eid", eventId, "typ", "queue"),
                Duration.ofMinutes(15)), seats.get(2))).isEqualTo(401); // queueToken access token yerine geçmez
        assertThat(hold(user, accessToken(user, eventId, Duration.ofSeconds(-5)), seats.get(2))).isEqualTo(401);
        TokenSigner forger = new TokenSigner(Map.of("k1", "another-key-another-key-another-key".getBytes(
                StandardCharsets.UTF_8)), "k1", Clock.systemUTC());
        assertThat(hold(user, forger.sign(Map.of("sub", user, "eid", eventId, "typ", "access"),
                Duration.ofMinutes(15)), seats.get(2))).isEqualTo(401);
    }
}
