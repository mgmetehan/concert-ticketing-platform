package com.concertticketing.booking.config;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/**
 * Hold zayıf noktaları: sonuç sayaçları, "Redis geçti ama PostgreSQL reddetti" sayacı ve Lua süresi.
 * Sayaçlar açılışta sıfırla kayda geçer, böylece hiç olay olmasa da Prometheus'ta görünür.
 */
@Component
public class HoldMetrics {

    private static final List<String> RESULTS = List.of("success", "replay", "redis_conflict", "pg_conflict", "error");

    private final MeterRegistry registry;
    private final Counter pgConflict;
    private final Timer luaHold;

    public HoldMetrics(MeterRegistry registry) {
        this.registry = registry;
        RESULTS.forEach(r -> Counter.builder("hold.attempts").tag("result", r)
                .description("Hold denemeleri, sonuca göre").register(registry));
        this.pgConflict = Counter.builder("hold.pg.conflict")
                .description("Redis'in geçirdiği ama PostgreSQL CAS'in reddettiği hold").register(registry);
        this.luaHold = Timer.builder("redis.lua.hold").publishPercentileHistogram()
                .description("Redis try_hold Lua çağrısı süresi").register(registry);
    }

    public void attempt(String result) {
        registry.counter("hold.attempts", "result", result).increment();
    }

    public void pgConflict() {
        pgConflict.increment();
        attempt("pg_conflict");
    }

    public <T> T timeLua(Supplier<T> call) {
        return luaHold.record(call);
    }
}
