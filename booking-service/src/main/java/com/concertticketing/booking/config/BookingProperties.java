package com.concertticketing.booking.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code app.*} değerleri config-repo/booking-service.yml'den gelir (CLAUDE.md §4.13). */
@Getter
@Setter
@ConfigurationProperties(prefix = "app")
public class BookingProperties {

    private int maxSeatsPerOrder = 4;
    private Hold hold = new Hold();

    @Getter
    @Setter
    public static class Hold {
        private int ttlSeconds = 600;
        private int redisGraceSeconds = 5;
        private int provisionalTtlSeconds = 30;
    }
}
