package com.concertticketing.gateway.filter;

import com.concertticketing.common.api.ApiHeaders;
import com.concertticketing.common.exception.ErrorCode;
import com.concertticketing.gateway.config.GatewayProperties;
import com.concertticketing.gateway.config.GatewayProperties.Bucket;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * redis-queue üzerinde token bucket: kullanıcı, IP ve (varsa) cihaz başına ayrı kova. Biri boşsa 429 + Retry-After.
 * redis-queue erişilemezse fail-closed 503 (CLAUDE.md §4.5).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RateLimitFilter implements GlobalFilter, Ordered {

    private final ReactiveStringRedisTemplate redis;
    private final GatewayProperties properties;
    private final GatewayErrors errors;
    private final DefaultRedisScript<List> script = script();

    private record Limit(String key, Bucket bucket) { }

    private record Verdict(boolean allowed, long retryAfterSeconds) { }

    /** Redis erişilemedi: istek geçirilmez (fail-closed). */
    private static final Verdict UNAVAILABLE = new Verdict(false, -1);

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // Reddetme Mono<Void> döndürür ve boş tamamlanır; zinciri o boşluğa bağlamayız, yoksa reddedilen istek de iletilir.
        return Flux.fromIterable(limits(exchange))
                .concatMap(this::consume)
                .filter(v -> !v.allowed())
                .next()
                .onErrorResume(DataAccessException.class, e -> {
                    log.warn("Rate limit store unavailable, failing closed: {}", e.toString());
                    return Mono.just(UNAVAILABLE);
                })
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(denied -> denied.map(v -> reject(exchange, v)).orElseGet(() -> chain.filter(exchange)));
    }

    private Mono<Void> reject(ServerWebExchange exchange, Verdict denied) {
        if (denied == UNAVAILABLE) {
            return errors.reject(exchange, ErrorCode.SERVICE_UNAVAILABLE, "Service temporarily unavailable",
                    Map.of("Retry-After", "5"));
        }
        return errors.reject(exchange, ErrorCode.TOO_MANY_REQUESTS, "Too many requests",
                Map.of("Retry-After", String.valueOf(Math.max(1, denied.retryAfterSeconds()))));
    }

    private List<Limit> limits(ServerWebExchange exchange) {
        var rl = properties.getRateLimit();
        var headers = exchange.getRequest().getHeaders();
        List<Limit> limits = new ArrayList<>();
        String user = headers.getFirst(ApiHeaders.USER_ID); // JwtAuthFilter yazdı, istemci sahteciliği silinmişti
        if (user != null) {
            limits.add(new Limit("rl:user:" + user, rl.getUser()));
        }
        limits.add(new Limit("rl:ip:" + clientIp(exchange), rl.getIp()));
        String device = headers.getFirst(ApiHeaders.DEVICE_ID);
        if (device != null && !device.isBlank() && device.length() <= 100) {
            limits.add(new Limit("rl:device:" + device, rl.getDevice()));
        }
        return limits;
    }

    /** Edge (nginx) {@code X-Forwarded-For}'a gerçek istemciyi sona ekler; en sağdaki kayıt güvenilirdir. */
    private static String clientIp(ServerWebExchange exchange) {
        String xff = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
        if (xff != null && !xff.isBlank()) {
            return xff.substring(xff.lastIndexOf(',') + 1).trim();
        }
        var remote = exchange.getRequest().getRemoteAddress();
        return remote == null ? "unknown" : remote.getAddress().getHostAddress();
    }

    @SuppressWarnings("unchecked")
    private Mono<Verdict> consume(Limit limit) {
        return redis.execute(script, List.of(limit.key()),
                        List.of(String.valueOf(limit.bucket().getCapacity()),
                                String.valueOf(limit.bucket().getRefillPerSecond())))
                .next()
                .map(r -> new Verdict(((Number) ((List<Object>) r).get(0)).longValue() == 1,
                        ((Number) ((List<Object>) r).get(1)).longValue()));
    }

    private static DefaultRedisScript<List> script() {
        DefaultRedisScript<List> s = new DefaultRedisScript<>();
        s.setLocation(new ClassPathResource("lua/token_bucket.lua"));
        s.setResultType(List.class);
        return s;
    }

    @Override
    public int getOrder() {
        return -90;
    }
}
