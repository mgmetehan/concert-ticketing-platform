package com.concertticketing.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import com.concertticketing.catalog.snapshot.AvailabilityCodec;
import com.concertticketing.catalog.snapshot.AvailabilitySnapshotService;
import com.concertticketing.catalog.support.AbstractCatalogIT;
import com.concertticketing.common.util.SeatKeys;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Random;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;

class AvailabilitySnapshotIT extends AbstractCatalogIT {

    static final int SEATS = 50_000;
    static long eventId;
    static List<Long> seatIds;

    @LocalServerPort
    int port;
    @Autowired
    StringRedisTemplate inventoryRedis;
    @Autowired
    AvailabilitySnapshotService service;

    @BeforeAll
    static void seed() {
        eventId = seedEvent(SEATS);
        seatIds = adminJdbc().queryForList("select seat_id from event_seats where event_id = ? order by seat_id",
                Long.class, eventId);
    }

    @Test
    void codecRoundTrip() {
        int[] states = new Random(7).ints(10_003, 0, 3).toArray();
        byte[] bitmap = AvailabilityCodec.encode(states);
        assertThat(bitmap).hasSize(2_501);
        assertThat(AvailabilityCodec.decode(bitmap, states.length)).isEqualTo(states);
    }

    @Test
    void snapshotReflectsHoldAndSale() throws Exception {
        int[] initial = fetch();
        assertThat(initial).hasSize(SEATS).containsOnly(AvailabilityCodec.FREE);

        inventoryRedis.opsForValue().set(SeatKeys.key(eventId, seatIds.get(0)), "holdA");
        inventoryRedis.opsForValue().set(SeatKeys.key(eventId, seatIds.get(1)), SeatKeys.SOLD);
        inventoryRedis.opsForValue().set(SeatKeys.key(eventId, seatIds.get(SEATS - 1)), SeatKeys.SOLD);
        service.refreshAll();

        int[] after = fetch();
        assertThat(after[0]).isEqualTo(AvailabilityCodec.HELD);
        assertThat(after[1]).isEqualTo(AvailabilityCodec.SOLD);
        assertThat(after[SEATS - 1]).isEqualTo(AvailabilityCodec.SOLD);
        assertThat(after[2]).isEqualTo(AvailabilityCodec.FREE);

        inventoryRedis.delete(SeatKeys.key(eventId, seatIds.get(0)));
        service.refreshAll();
        assertThat(fetch()[0]).isEqualTo(AvailabilityCodec.FREE);
    }

    @Test
    void headersAndUnknownEvent() throws Exception {
        HttpResponse<byte[]> res = get("/events/" + eventId + "/availability");
        assertThat(res.statusCode()).isEqualTo(200);
        assertThat(res.headers().firstValue("Cache-Control")).hasValueSatisfying(v -> assertThat(v)
                .contains("public").contains("max-age=2"));
        assertThat(res.headers().firstValue("X-Snapshot-Version")).isPresent();
        assertThat(res.headers().firstValue("X-Generated-At")).isPresent();
        assertThat(res.headers().firstValue("Content-Encoding")).hasValue("gzip");
        assertThat(get("/events/999999/availability").statusCode()).isEqualTo(404);
    }

    private int[] fetch() throws Exception {
        HttpResponse<byte[]> res = get("/events/" + eventId + "/availability");
        byte[] raw;
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(res.body()))) {
            raw = in.readAllBytes();
        }
        assertThat(raw).hasSize((SEATS + 3) / 4);
        return AvailabilityCodec.decode(raw, SEATS);
    }

    private HttpResponse<byte[]> get(String path) throws Exception {
        // Accept-Encoding gönderilmez: java HttpClient gzip'i açmaz, gövde ham gzip gelir
        return HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofByteArray());
    }
}
