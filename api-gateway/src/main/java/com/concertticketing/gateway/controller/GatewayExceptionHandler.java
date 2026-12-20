package com.concertticketing.gateway.controller;

import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.common.exception.BusinessException;
import com.concertticketing.common.exception.ErrorCode;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ServerWebInputException;

/** Reactive gateway'in kendi uçları için (servislerdeki servlet handler burada çalışmaz). */
@RestControllerAdvice
public class GatewayExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiResponse<Void>> business(BusinessException e) {
        return ResponseEntity.status(HttpStatusCode.valueOf(e.getErrorCode().getHttpStatus()))
                .body(ApiResponse.error(e.getErrorCode(), e.getMessage()));
    }

    @ExceptionHandler(ServerWebInputException.class)
    public ResponseEntity<ApiResponse<Void>> badInput(ServerWebInputException e) {
        return ResponseEntity.status(ErrorCode.VALIDATION_ERROR.getHttpStatus())
                .body(ApiResponse.error(ErrorCode.VALIDATION_ERROR, "Invalid request parameters"));
    }
}
