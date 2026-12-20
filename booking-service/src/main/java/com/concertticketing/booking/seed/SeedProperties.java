package com.concertticketing.booking.seed;

import java.time.Instant;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code seed.event.*}: test ve demo için küçük/yakın etkinlik üretmeyi sağlar (değerler config-repo'dadır). */
@Getter
@Setter
@ConfigurationProperties(prefix = "seed.event")
public class SeedProperties {

    private int seatCount = 50_000;
    /** Boşsa şimdiden 1 gün sonra. */
    private Instant saleStartsAt;
}
