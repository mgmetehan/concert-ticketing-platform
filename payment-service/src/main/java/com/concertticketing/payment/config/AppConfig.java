package com.concertticketing.payment.config;

import com.concertticketing.common.outbox.JdbcOutboxWriter;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

@Configuration
public class AppConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public JdbcOutboxWriter outboxWriter(JdbcTemplate jdbc, JsonMapper mapper, Clock clock) {
        return new JdbcOutboxWriter(jdbc, mapper, clock);
    }
}
