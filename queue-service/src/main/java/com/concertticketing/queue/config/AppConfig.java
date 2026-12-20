package com.concertticketing.queue.config;

import com.concertticketing.common.security.TokenSigner;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Map;
import java.util.random.RandomGenerator;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(QueueProperties.class)
public class AppConfig {

    static final String ACTIVE_KID = "k1";

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    /** Çekiliş ve retryAfter jitter'ı için; testlerde seed'li bir üreteçle değiştirilir. */
    @Bean
    public RandomGenerator randomGenerator() {
        return new SecureRandom();
    }

    @Bean
    public TokenSigner tokenSigner(@Value("${app.security.token-signing-key}") String key, Clock clock) {
        return new TokenSigner(Map.of(ACTIVE_KID, key.getBytes(StandardCharsets.UTF_8)), ACTIVE_KID, clock);
    }
}
