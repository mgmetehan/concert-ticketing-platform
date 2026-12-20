package com.concertticketing.booking.client;

import com.concertticketing.common.api.ApiHeaders;
import feign.RequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;

/** Bilinçli olarak @Configuration değil: yalnızca PaymentClient'a uygulanır. */
public class PaymentClientConfig {

    @Bean
    public RequestInterceptor internalTokenInterceptor(@Value("${app.security.internal-token}") String token) {
        return template -> template.header(ApiHeaders.INTERNAL_TOKEN, token);
    }
}
