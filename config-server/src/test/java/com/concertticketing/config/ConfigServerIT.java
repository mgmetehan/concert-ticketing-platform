package com.concertticketing.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ConfigServerIT {

    @LocalServerPort
    int port;

    private String get(String path) throws Exception {
        HttpResponse<String> r = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(r.statusCode()).isEqualTo(200);
        return r.body();
    }

    @Test
    void bookingServiceLocalHasPortAndDatasourceUrl() throws Exception {
        String body = get("/booking-service/local");
        assertThat(body).contains("\"server.port\":8103");
        assertThat(body).contains("spring.datasource.url");
        assertThat(body).contains("jdbc:postgresql://localhost:5432");
    }

    @Test
    void applicationDockerHasContainerPostgresAddress() throws Exception {
        assertThat(get("/application/docker")).contains("jdbc:postgresql://postgres:5432");
    }

    @Test
    void placeholdersAreReturnedUnresolved() throws Exception {
        assertThat(get("/booking-service/local")).contains("${APP_INTERNAL_TOKEN}").contains("${POSTGRES_PASSWORD}");
    }
}
