package com.concertticketing.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.booking.service.HoldSweepService;
import com.concertticketing.booking.service.PaymentTransitionService;
import com.concertticketing.booking.support.AbstractIntegrationTest;
import com.concertticketing.booking.support.ApiClient;
import com.concertticketing.booking.support.TestDataFactory;
import com.concertticketing.common.exception.GoneException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/** Sweeper ile begin-payment sınırda yarışır: her iterasyonda yalnızca biri kazanır, değişmez kurallar bozulmaz. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ExpiryVsPaymentRaceIT extends AbstractIntegrationTest {

    static final int ITERATIONS = 200;

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    HoldSweepService sweeper;
    @Autowired
    PaymentTransitionService paymentTransition;

    @Test
    void exactlyOneSideWinsEveryIteration() throws Exception {
        ApiClient api = new ApiClient(port);
        TestDataFactory data = new TestDataFactory(jdbc);
        long eventId = data.createEvent(ITERATIONS);
        List<Long> seats = data.seatIds(eventId);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        int paymentWins = 0;
        int expiryWins = 0;

        for (int i = 0; i < ITERATIONS; i++) {
            String user = "racer-" + eventId + "-" + i;
            long seat = seats.get(i);
            long orderId = api.hold(eventId, user, "k" + i, List.of(seat)).orderId();
            // süre sınırın birkaç ms ötesinde: iki taraf da "geçerli" ve "dolmuş" görebilir
            long jitterMs = ThreadLocalRandom.current().nextLong(0, 15);
            jdbc.update("update orders set hold_expires_at = now() + make_interval(secs => ?) where id = ?",
                    jitterMs / 1000.0, orderId);
            jdbc.update("update event_seats set hold_expires_at = now() + make_interval(secs => ?) where order_id = ?",
                    jitterMs / 1000.0, orderId);

            CountDownLatch go = new CountDownLatch(1);
            Future<Boolean> payer = pool.submit(() -> {
                go.await();
                try {
                    paymentTransition.beginPayment(orderId, user);
                    return true;
                } catch (GoneException e) {
                    return false;
                }
            });
            Future<?> sweep = pool.submit(() -> {
                go.await();
                Thread.sleep(jitterMs);
                sweeper.sweepExpiredHolds();
                return null;
            });
            go.countDown();
            boolean paymentStarted = payer.get();
            sweep.get();
            sweeper.sweepExpiredHolds(); // sınırda kaçan süresi dolmuşlar için ikinci tur

            String status = jdbc.queryForObject("select status from orders where id = ?", String.class, orderId);
            String seatStatus = data.seatStatus(eventId, seat);
            if (paymentStarted) {
                paymentWins++;
                assertThat(status).as("iteration %d", i).isEqualTo("PAYMENT_PENDING");
                assertThat(seatStatus).as("iteration %d seat", i).isEqualTo("HELD");
            } else {
                expiryWins++;
                assertThat(status).as("iteration %d", i).isEqualTo("EXPIRED");
                assertThat(seatStatus).as("iteration %d seat", i).isEqualTo("AVAILABLE");
            }
        }
        pool.shutdown();

        assertThat(paymentWins + expiryWins).isEqualTo(ITERATIONS);
        assertNoInvariantViolations();
    }

    /** scripts/invariant-check.sql'deki 5 sorguyu çalıştırır; hiçbiri satır döndürmemelidir. */
    private void assertNoInvariantViolations() throws Exception {
        String sql = Files.readString(Path.of("..", "scripts", "invariant-check.sql")).lines()
                .filter(l -> !l.strip().startsWith("--")).reduce("", (a, b) -> a + "\n" + b);
        List<String> violations = new ArrayList<>();
        for (String statement : sql.split(";")) {
            String query = statement.strip();
            if (!query.isEmpty()) {
                jdbc.queryForList(query).forEach(row -> violations.add(row.toString()));
            }
        }
        assertThat(violations).isEmpty();
    }
}
