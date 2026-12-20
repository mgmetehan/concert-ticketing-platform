package com.concertticketing.gateway.filter;

import com.concertticketing.common.api.ApiHeaders;
import com.concertticketing.common.exception.ErrorCode;
import com.concertticketing.common.exception.UnauthorizedException;
import com.concertticketing.common.security.TokenSigner;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Kimlik kapısı. İstemciden gelen {@code X-User-Id} ve {@code X-Internal-Token} her zaman silinir (sahtecilik yok);
 * geçerli JWT'den {@code X-User-Id} yeniden yazılır. {@code /internal/**} uçları gateway'den geçmez.
 * Herkese açık tek uç, CDN'in önbelleğe aldığı katalog okumalarıdır (GET /api/catalog/**).
 */
@Component
@RequiredArgsConstructor
public class JwtAuthFilter implements GlobalFilter, Ordered {

    static final String USER_TYPE = "user";
    private static final String BEARER = "Bearer ";

    private final TokenSigner signer;
    private final GatewayErrors errors;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        var request = exchange.getRequest();
        String path = request.getPath().value();
        if (path.contains("/internal/") || path.endsWith("/internal")) {
            return errors.reject(exchange, ErrorCode.NOT_FOUND, "Not found");
        }
        var cleaned = request.mutate().headers(h -> {
            h.remove(ApiHeaders.USER_ID);
            h.remove(ApiHeaders.INTERNAL_TOKEN);
        });
        if (request.getMethod() == HttpMethod.GET && path.startsWith("/api/catalog/")) {
            return chain.filter(exchange.mutate().request(cleaned.build()).build());
        }
        Map<String, Object> claims;
        try {
            claims = signer.verify(bearer(request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION)));
        } catch (UnauthorizedException e) {
            return errors.reject(exchange, ErrorCode.UNAUTHORIZED, "Missing or invalid token");
        }
        Object sub = claims.get("sub");
        if (!USER_TYPE.equals(claims.get("typ")) || !(sub instanceof String userId) || userId.isBlank()) {
            return errors.reject(exchange, ErrorCode.UNAUTHORIZED, "Missing or invalid token");
        }
        if (!Boolean.TRUE.equals(claims.get("reg"))) {
            return errors.reject(exchange, ErrorCode.FORBIDDEN, "Account is not registered");
        }
        var authenticated = cleaned.header(ApiHeaders.USER_ID, userId).build();
        return chain.filter(exchange.mutate().request(authenticated).build());
    }

    private static String bearer(String header) {
        return header != null && header.startsWith(BEARER) ? header.substring(BEARER.length()).trim() : null;
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
