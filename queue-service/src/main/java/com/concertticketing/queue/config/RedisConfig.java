package com.concertticketing.queue.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/** queue-service yalnızca redis-queue'ya bağlanır (bulkhead: envanter Redis'ine dokunmaz). */
@Configuration
public class RedisConfig {

    @Bean
    public LettuceConnectionFactory queueConnectionFactory(@Value("${infra.redis-queue.host}") String host,
                                                           @Value("${infra.redis-queue.port}") int port) {
        return new LettuceConnectionFactory(new RedisStandaloneConfiguration(host, port));
    }

    @Bean
    public StringRedisTemplate queueRedisTemplate(LettuceConnectionFactory queueConnectionFactory) {
        return new StringRedisTemplate(queueConnectionFactory);
    }
}
