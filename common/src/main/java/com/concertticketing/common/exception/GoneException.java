package com.concertticketing.common.exception;

import java.util.Map;

public class GoneException extends BusinessException {

    public GoneException(String message) {
        super(ErrorCode.GONE, message);
    }

    public GoneException(String message, Map<String, Object> details) {
        super(ErrorCode.GONE, message, details);
    }
}
