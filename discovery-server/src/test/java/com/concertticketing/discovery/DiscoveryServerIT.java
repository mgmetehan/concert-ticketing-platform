package com.concertticketing.discovery;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DiscoveryServerIT {

    @LocalServerPort
    int port;

    private HttpResponse<String> get(String accept) throws Exception {
        return HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/eureka/apps"))
                        .header("Accept", accept).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void eurekaAppsReturns200() throws Exception {
        assertThat(get("application/xml").statusCode()).isEqualTo(200);
    }

    @Test
    void eurekaAppsReturnsJsonWhenAsked() throws Exception {
        HttpResponse<String> r = get("application/json");
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.headers().firstValue("Content-Type").orElse("")).contains("json");
        assertThat(r.body()).contains("applications");
    }
}
