package com.concertticketing.booking;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.booking.support.AbstractIntegrationTest;
import com.concertticketing.booking.support.ApiClient;
import com.concertticketing.booking.support.TestDataFactory;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;

/** Hesap başına etkinlik başına toplam 4 koltuk: HELD, PAYMENT_PENDING ve PAID order'lar dahil. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SeatLimitIT extends AbstractIntegrationTest {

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
        eventId = data.createEvent(20);
        seats = data.seatIds(eventId);
    }

    @Test
    void paidSeatsCountTowardsTheLimit() {
        String alice = "alice-" + eventId;
        data.createOrder(eventId, alice, "PAID", 3);

        ApiClient.Resp tooMany = api.hold(eventId, alice, "k1", seats.subList(0, 2));
        ApiClient.Resp fits = api.hold(eventId, alice, "k2", seats.subList(2, 3));

        assertThat(tooMany.status()).isEqualTo(422);
        assertThat(data.seatStatus(eventId, seats.get(0))).isEqualTo("AVAILABLE"); // reddedilen istek koltuk tutmaz
        assertThat(fits.status()).isEqualTo(201);
    }

    @Test
    void fourSeatsInTwoOrdersIsTheCeiling() {
        String bob = "bob-" + eventId;
        data.createOrder(eventId, bob, "PAID", 2);
        assertThat(api.hold(eventId, bob, "k1", seats.subList(0, 2)).status()).isEqualTo(201);

        // aktif hold zaten var ama sınır dolu: 409 değil 422
        assertThat(api.hold(eventId, bob, "k2", seats.subList(2, 3)).status()).isEqualTo(422);
    }

    @Test
    void expiredAndCancelledOrdersDoNotCount() {
        String carol = "carol-" + eventId;
        data.createOrder(eventId, carol, "EXPIRED", 4);
        data.createOrder(eventId, carol, "CANCELLED", 4);

        assertThat(api.hold(eventId, carol, "k1", seats.subList(0, 4)).status()).isEqualTo(201);
    }

    @Test
    void limitIsPerEvent() {
        String dave = "dave-" + eventId;
        long other = data.createEvent(5);
        data.createOrder(other, dave, "PAID", 4);

        assertThat(api.hold(eventId, dave, "k1", seats.subList(0, 4)).status()).isEqualTo(201);
    }
}
