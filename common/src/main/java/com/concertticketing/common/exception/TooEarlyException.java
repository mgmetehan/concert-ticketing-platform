package com.concertticketing.common.exception;

import java.util.Map;

/** Satış/kuyruk henüz açılmadı (425). */
public class TooEarlyException extends BusinessException {

    public TooEarlyException(String message) {
        super(ErrorCode.TOO_EARLY, message);
    }

    public TooEarlyException(String message, Map<String, Object> details) {
        super(ErrorCode.TOO_EARLY, message, details);
    }
}
