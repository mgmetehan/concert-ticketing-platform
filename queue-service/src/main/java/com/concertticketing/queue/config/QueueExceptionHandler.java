package com.concertticketing.queue.config;

import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.common.exception.ErrorCode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** redis-queue erişilemezse fail-closed: kimse kuyruğu atlayamaz, istemci 503 alıp tekrar dener. */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class QueueExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(QueueExceptionHandler.class);

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ApiResponse<Void>> handleRedisDown(DataAccessException e) {
        log.error("redis-queue unavailable, failing closed: {}", e.toString());
        return ResponseEntity.status(ErrorCode.SERVICE_UNAVAILABLE.getHttpStatus())
                .header("Retry-After", "5")
                .body(ApiResponse.error(ErrorCode.SERVICE_UNAVAILABLE, "Queue temporarily unavailable"));
    }
}
