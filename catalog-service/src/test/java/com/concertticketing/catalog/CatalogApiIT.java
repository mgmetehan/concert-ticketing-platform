package com.concertticketing.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.concertticketing.catalog.support.AbstractCatalogIT;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

class CatalogApiIT extends AbstractCatalogIT {

    static long eventId;

    @LocalServerPort
    int port;
    @Autowired
    JdbcTemplate appJdbc; // catalog_ro bağlantısı
    final JsonMapper mapper = JsonMapper.builder().build();

    @BeforeAll
    static void seed() {
        eventId = seedEvent(50_000);
    }

    private HttpResponse<String> get(String path, String... headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        for (int i = 0; i < headers.length; i += 2) {
            b.header(headers[i], headers[i + 1]);
        }
        return HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void seatMapHas50000SeatsAndImmutableCacheHeaders() throws Exception {
        HttpResponse<String> r = get("/events/" + eventId + "/seatmap?v=1");
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(r.body()).get("seats")).hasSize(50_000);
        assertThat(mapper.readTree(r.body()).at("/seats/0/r").asInt()).isPositive(); // projection alias eşleşmesi
        assertThat(mapper.readTree(r.body()).at("/seats/0/t").asInt()).isBetween(1, 5);
        assertThat(r.headers().firstValue("Cache-Control").orElse(""))
                .contains("public").contains("max-age=31536000").contains("immutable");
        assertThat(r.headers().firstValue("ETag")).isPresent();
    }

    @Test
    void matchingEtagReturns304() throws Exception {
        String etag = get("/events/" + eventId + "/seatmap?v=1").headers().firstValue("ETag").orElseThrow();
        assertThat(get("/events/" + eventId + "/seatmap?v=1", "If-None-Match", etag).statusCode()).isEqualTo(304);
    }

    @Test
    void unknownMapVersionIs404() throws Exception {
        assertThat(get("/events/" + eventId + "/seatmap?v=99").statusCode()).isEqualTo(404);
    }

    @Test
    void eventDetailsCarryArtist() throws Exception {
        HttpResponse<String> r = get("/events/" + eventId);
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(mapper.readTree(r.body()).at("/data/artist").asString()).isEqualTo("The Headliners");
    }

    @Test
    void catalogRoCannotWrite() {
        assertThatThrownBy(() -> appJdbc.update("insert into venues(name) values ('hack')"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("permission denied");
    }
}
