package com.concertticketing.common.exception;

import java.util.Map;

/** Bağımlılık yok, güvenli tarafta kapanır (503). */
public class ServiceUnavailableException extends BusinessException {

    public ServiceUnavailableException(String message) {
        super(ErrorCode.SERVICE_UNAVAILABLE, message);
    }

    public ServiceUnavailableException(String message, Map<String, Object> details) {
        super(ErrorCode.SERVICE_UNAVAILABLE, message, details);
    }
}
