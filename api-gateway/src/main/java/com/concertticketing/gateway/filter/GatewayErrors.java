package com.concertticketing.gateway.filter;

import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.common.exception.ErrorCode;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/** Filtrelerin reddettiği istekler için servislerle aynı {@link ApiResponse} zarfını yazar. */
@Component
@RequiredArgsConstructor
public class GatewayErrors {

    private final JsonMapper mapper;

    public Mono<Void> reject(ServerWebExchange exchange, ErrorCode code, String message) {
        return reject(exchange, code, message, Map.of());
    }

    public Mono<Void> reject(ServerWebExchange exchange, ErrorCode code, String message, Map<String, String> headers) {
        var response = exchange.getResponse();
        response.setStatusCode(HttpStatusCode.valueOf(code.getHttpStatus()));
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        headers.forEach((k, v) -> response.getHeaders().set(k, v));
        DataBuffer body = response.bufferFactory().wrap(mapper.writeValueAsBytes(ApiResponse.error(code, message)));
        return response.writeWith(Mono.just(body));
    }
}
