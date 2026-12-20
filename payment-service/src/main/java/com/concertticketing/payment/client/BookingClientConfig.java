package com.concertticketing.payment.client;

import com.concertticketing.common.api.ApiHeaders;
import com.concertticketing.common.exception.ConflictException;
import com.concertticketing.common.exception.GoneException;
import com.concertticketing.common.exception.NotFoundException;
import feign.RequestInterceptor;
import feign.codec.ErrorDecoder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;

/** Bilinçli olarak @Configuration değil: yalnızca BookingClient'a uygulanır. */
public class BookingClientConfig {

    @Bean
    public RequestInterceptor internalTokenInterceptor(@Value("${app.security.internal-token}") String token) {
        return template -> template.header(ApiHeaders.INTERNAL_TOKEN, token);
    }

    /** booking-service'in iş hatalarını aynı anlamlı exception'lara çevirir; diğerleri Feign hatası olarak kalır. */
    @Bean
    public ErrorDecoder bookingErrorDecoder() {
        ErrorDecoder fallback = new ErrorDecoder.Default();
        return (methodKey, response) -> switch (response.status()) {
            case 404 -> new NotFoundException("Order not found");
            case 409 -> new ConflictException("Order cannot be paid in its current state");
            case 410 -> new GoneException("Hold expired");
            default -> fallback.decode(methodKey, response);
        };
    }
}
