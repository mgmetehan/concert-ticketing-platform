package com.concertticketing.gateway.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

@Getter
@Setter
@ConfigurationProperties(prefix = "app.gateway")
public class GatewayProperties {

    private int devTokenMinutes = 60;
    private RateLimit rateLimit = new RateLimit();

    @Getter
    @Setter
    public static class RateLimit {
        private Bucket user = new Bucket(20, 10);
        private Bucket ip = new Bucket(100, 50);
        private Bucket device = new Bucket(30, 15);
    }

    @Getter
    @Setter
    public static class Bucket {
        private int capacity;
        private double refillPerSecond;

        public Bucket() {
        }

        public Bucket(int capacity, double refillPerSecond) {
            this.capacity = capacity;
            this.refillPerSecond = refillPerSecond;
        }
    }
}
