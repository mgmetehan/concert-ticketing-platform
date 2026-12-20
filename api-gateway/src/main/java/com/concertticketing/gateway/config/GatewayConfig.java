package com.concertticketing.gateway.config;

import com.concertticketing.common.security.TokenSigner;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;

/** Gateway yalnızca redis-queue'ya bağlanır (rate limit). Boot'un ReactiveStringRedisTemplate'i bu fabrikayı kullanır. */
@Configuration
@EnableConfigurationProperties(GatewayProperties.class)
public class GatewayConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public TokenSigner tokenSigner(@Value("${app.security.token-signing-key}") String key, Clock clock) {
        return new TokenSigner(Map.of("k1", key.getBytes(StandardCharsets.UTF_8)), "k1", clock);
    }

    @Bean
    public LettuceConnectionFactory queueConnectionFactory(@Value("${infra.redis-queue.host}") String host,
                                                           @Value("${infra.redis-queue.port}") int port,
                                                           @Value("${infra.redis-queue.timeout-ms:500}") long timeoutMs) {
        // kısa komut zaman aşımı: rate limit Redis'i takılırsa istek asılı kalmaz, 503'e düşer
        LettuceClientConfiguration client = LettuceClientConfiguration.builder()
                .commandTimeout(Duration.ofMillis(timeoutMs)).build();
        return new LettuceConnectionFactory(new RedisStandaloneConfiguration(host, port), client);
    }
}
