package com.concertticketing.booking.config;

import com.concertticketing.booking.security.AccessTokenInterceptor;
import com.concertticketing.common.security.TokenSigner;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** {@code app.security.access-token.enabled=true} iken hold oluşturma accessToken ister. */
@Configuration
@ConditionalOnProperty(name = "app.security.access-token.enabled", havingValue = "true")
public class AccessTokenConfig implements WebMvcConfigurer {

    private final AccessTokenInterceptor interceptor;

    public AccessTokenConfig(@Value("${app.security.token-signing-key}") String key, Clock clock) {
        TokenSigner signer = new TokenSigner(Map.of("k1", key.getBytes(StandardCharsets.UTF_8)), "k1", clock);
        this.interceptor = new AccessTokenInterceptor(signer);
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(interceptor).addPathPatterns("/events/{eventId}/holds").order(0);
    }
}
