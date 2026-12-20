package com.concertticketing.booking.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/** booking-service yalnızca redis-inventory'ye bağlanır (redis-queue ile ayrı bulkhead). */
@Configuration
public class RedisConfig {

    @Bean
    public LettuceConnectionFactory inventoryConnectionFactory(@Value("${infra.redis-inventory.host}") String host,
                                                               @Value("${infra.redis-inventory.port}") int port) {
        return new LettuceConnectionFactory(new RedisStandaloneConfiguration(host, port));
    }

    @Bean
    public StringRedisTemplate inventoryRedisTemplate(
            @Qualifier("inventoryConnectionFactory") LettuceConnectionFactory factory) {
        return new StringRedisTemplate(factory);
    }
}
