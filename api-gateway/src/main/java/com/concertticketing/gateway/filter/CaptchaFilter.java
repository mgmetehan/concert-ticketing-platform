package com.concertticketing.gateway.filter;

import com.concertticketing.common.exception.ErrorCode;
import com.concertticketing.gateway.captcha.CaptchaVerifier;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** {@code POST /api/queue/events/{id}/queue/join} için geçerli {@code X-Captcha-Token} ister, yoksa 403. */
@Slf4j
@Component
@RequiredArgsConstructor
public class CaptchaFilter implements GlobalFilter, Ordered {

    public static final String HEADER = "X-Captcha-Token";
    private static final Pattern JOIN = Pattern.compile("^/api/queue/events/[^/]+/queue/join/?$");

    private final CaptchaVerifier verifier;
    private final GatewayErrors errors;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        var request = exchange.getRequest();
        if (request.getMethod() != HttpMethod.POST || !JOIN.matcher(request.getPath().value()).matches()) {
            return chain.filter(exchange);
        }
        String token = request.getHeaders().getFirst(HEADER);
        try {
            if (token == null || !verifier.verify(token)) {
                return errors.reject(exchange, ErrorCode.FORBIDDEN, "Captcha verification failed");
            }
        } catch (RuntimeException e) {
            // sağlayıcı çöktü: fail-soft (kuyruğa girişi durdurmaz; rate limit ve kuyruk yine korur)
            log.warn("Captcha provider unavailable, letting the request through: {}", e.toString());
        }
        return chain.filter(exchange);
    }

    @Override
    public int getOrder() {
        return -80;
    }
}
