package com.concertticketing.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.concertticketing.common.event.EventEnvelope;
import com.concertticketing.common.event.EventTypes;
import com.concertticketing.common.event.OrderPaidEvent;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.kafka.ConfluentKafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class NotificationIT {

    static final String TOKEN = "test-internal-token";
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");
    static final ConfluentKafkaContainer KAFKA = new ConfluentKafkaContainer("confluentinc/cp-kafka:7.5.0");
    static final AtomicLong ORDER_SEQ = new AtomicLong(5_000);

    static {
        POSTGRES.start();
        KAFKA.start();
    }

    @DynamicPropertySource
    static void infra(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("spring.kafka.bootstrap-servers", KAFKA::getBootstrapServers);
        // kısa üstel bekleme: 5 deneme = 0, 0.2, 0.6, 1.4, 2.4 sn
        r.add("app.kafka.retry.initial-ms", () -> "200");
        r.add("app.kafka.retry.max-ms", () -> "1000");
    }

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    KafkaTemplate<String, String> kafka;
    @Autowired
    JsonMapper mapper;

    @AfterEach
    void healMailProvider() throws Exception {
        setFailRate(0);
    }

    private String envelope(long orderId, String email) {
        OrderPaidEvent event = new OrderPaidEvent(orderId, 1L, "u-" + orderId, email, List.of(11L, 12L), 20_000,
                Instant.now());
        return mapper.writeValueAsString(EventEnvelope.of(mapper, EventTypes.ORDER_PAID, event, Instant.now()));
    }

    private void publish(long orderId, String json) throws Exception {
        kafka.send(EventTypes.TOPIC_ORDER_EVENTS, String.valueOf(orderId), json).get();
    }

    private int mails(long orderId) {
        return jdbc.queryForObject("select count(*) from mock_emails where email_key = ?", Integer.class,
                orderId + ":TICKET");
    }

    private String dispatchStatus(long orderId) {
        return jdbc.queryForList("select status from email_dispatch where email_key = ?", String.class,
                orderId + ":TICKET").stream().findFirst().orElse(null);
    }

    private HttpResponse<String> call(String method, String path, String body, String token) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            b.header("X-Internal-Token", token);
        }
        return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void setFailRate(double rate) throws Exception {
        call("POST", "/internal/mock/email/config", "{\"failRate\":" + rate + "}", TOKEN);
    }

    @Test
    void orderPaidProducesOneMockEmail() throws Exception {
        long orderId = ORDER_SEQ.incrementAndGet();

        publish(orderId, envelope(orderId, "buyer@example.com"));

        await().atMost(Duration.ofSeconds(20)).until(() -> mails(orderId) == 1);
        await().atMost(Duration.ofSeconds(5)).until(() -> "SENT".equals(dispatchStatus(orderId)));
        // posta kutusu ucu
        HttpResponse<String> res = call("GET", "/internal/mock/emails?orderId=" + orderId, null, TOKEN);
        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(res.body()).at("/data/0/emailKey").asText()).isEqualTo(orderId + ":TICKET");
        assertThat(mapper.readTree(res.body()).at("/data/0/toAddress").asText()).isEqualTo("buyer@example.com");
    }

    @Test
    void sameMessageProcessedTwiceStillOneEmail() throws Exception {
        long orderId = ORDER_SEQ.incrementAndGet();
        long sentinel = ORDER_SEQ.incrementAndGet();
        String message = envelope(orderId, "dup@example.com");

        publish(orderId, message);
        publish(orderId, message);                        // aynı mesaj (aynı eventId)
        publish(orderId, envelope(orderId, "dup@example.com")); // yeniden üretilmiş olay (farklı eventId)
        publish(sentinel, envelope(sentinel, "s@example.com"));

        await().atMost(Duration.ofSeconds(20)).until(() -> mails(sentinel) == 1 && mails(orderId) >= 1);
        assertThat(mails(orderId)).isEqualTo(1);
    }

    @Test
    void shortProviderOutageIsRetriedUntilDelivered() throws Exception {
        long orderId = ORDER_SEQ.incrementAndGet();
        setFailRate(1);

        publish(orderId, envelope(orderId, "late@example.com"));
        Thread.sleep(500); // ilk denemeler başarısız
        assertThat(mails(orderId)).isZero();
        setFailRate(0);

        await().atMost(Duration.ofSeconds(20)).until(() -> mails(orderId) == 1);
        assertThat(mails(orderId)).isEqualTo(1);
    }

    @Test
    void poisonMessageEndsInDeadLetterTopicAndDoesNotBlockTheQueue() throws Exception {
        long poisonOrder = ORDER_SEQ.incrementAndGet();
        long goodOrder = ORDER_SEQ.incrementAndGet();
        String poisonId = UUID.randomUUID().toString();
        // OrderPaid ama payload bozuk (orderId yok): her denemede ayrıştırma hatası
        String poison = "{\"eventId\":\"" + poisonId + "\",\"type\":\"OrderPaid\",\"occurredAt\":\""
                + Instant.now() + "\",\"payload\":{\"bogus\":true}}";

        publish(poisonOrder, poison);
        publish(goodOrder, envelope(goodOrder, "ok@example.com"));

        await().atMost(Duration.ofSeconds(30)).until(() -> mails(goodOrder) == 1);
        assertThat(mails(poisonOrder)).isZero();
        assertThat(dlt()).anyMatch(v -> v.contains(poisonId));
    }

    @Test
    void orderWithoutContactEmailSendsNothing() throws Exception {
        long orderId = ORDER_SEQ.incrementAndGet();
        long sentinel = ORDER_SEQ.incrementAndGet();
        String message = envelope(orderId, null);

        publish(orderId, message);
        publish(sentinel, envelope(sentinel, "s@example.com"));

        await().atMost(Duration.ofSeconds(20)).until(() -> mails(sentinel) == 1);
        assertThat(mails(orderId)).isZero();
        assertThat(dispatchStatus(orderId)).isNull();
    }

    @Test
    void sendingRecordIsCheckedOnRetryBeforeResending() throws Exception {
        // çökme 1: gönderim bitti ama SENT işaretlenmeden süreç öldü -> tekrar gönderilmemeli
        long crashedAfterSend = ORDER_SEQ.incrementAndGet();
        jdbc.update("insert into email_dispatch (email_key, order_id, status) values (?, ?, 'SENDING')",
                crashedAfterSend + ":TICKET", crashedAfterSend);
        jdbc.update("insert into mock_emails (email_key, to_address, subject, body) values (?, 'x@example.com', 's', 'b')",
                crashedAfterSend + ":TICKET");
        // çökme 2: hak alındı ama gönderim hiç olmadı -> bu sefer gönderilmeli
        long crashedBeforeSend = ORDER_SEQ.incrementAndGet();
        jdbc.update("insert into email_dispatch (email_key, order_id, status) values (?, ?, 'SENDING')",
                crashedBeforeSend + ":TICKET", crashedBeforeSend);

        publish(crashedAfterSend, envelope(crashedAfterSend, "a@example.com"));
        publish(crashedBeforeSend, envelope(crashedBeforeSend, "b@example.com"));

        await().atMost(Duration.ofSeconds(20)).until(() -> mails(crashedBeforeSend) == 1
                && "SENT".equals(dispatchStatus(crashedAfterSend)));
        assertThat(mails(crashedAfterSend)).isEqualTo(1);
        assertThat(dispatchStatus(crashedBeforeSend)).isEqualTo("SENT");
    }

    @Test
    void internalEndpointsRequireTheInternalToken() throws Exception {
        assertThat(call("GET", "/internal/mock/emails?orderId=1", null, null).statusCode()).isEqualTo(401);
        assertThat(call("POST", "/internal/mock/email/config", "{\"failRate\":1}", "wrong").statusCode())
                .isEqualTo(401);
        assertThat(call("POST", "/internal/mock/email/config", "{\"failRate\":2}", TOKEN).statusCode())
                .isEqualTo(422);
    }

    private List<String> dlt() {
        Properties p = new Properties();
        p.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        p.put(ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID());
        p.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        p.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        p.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(p)) {
            consumer.subscribe(List.of(EventTypes.TOPIC_ORDER_EVENTS + ".DLT"));
            List<String> values = new java.util.ArrayList<>();
            await().atMost(Duration.ofSeconds(20)).until(() -> {
                consumer.poll(Duration.ofMillis(500)).forEach(r -> values.add(r.value()));
                return !values.isEmpty();
            });
            return values;
        }
    }
}
