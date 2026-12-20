package com.concertticketing.common.api;

import com.concertticketing.common.exception.ErrorCode;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Map;
import lombok.Getter;

/** Tüm API yanıtlarının zarfı: success, data (hatada null), error (başarıda null). */
@Getter
public class ApiResponse<T> {

    private final boolean success;
    private final T data;
    private final ApiError error;

    @JsonCreator
    public ApiResponse(@JsonProperty("success") boolean success,
                       @JsonProperty("data") T data,
                       @JsonProperty("error") ApiError error) {
        this.success = success;
        this.data = data;
        this.error = error;
    }

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null);
    }

    public static <T> ApiResponse<T> error(ErrorCode code, String message) {
        return error(code, message, Map.of());
    }

    public static <T> ApiResponse<T> error(ErrorCode code, String message, Map<String, Object> details) {
        return new ApiResponse<>(false, null, new ApiError(code.name(), message, details));
    }

    @Getter
    public static class ApiError {

        private final String code;
        private final String message;
        private final Map<String, Object> details;

        @JsonCreator
        public ApiError(@JsonProperty("code") String code,
                        @JsonProperty("message") String message,
                        @JsonProperty("details") Map<String, Object> details) {
            this.code = code;
            this.message = message;
            this.details = details == null ? Map.of() : Map.copyOf(details);
        }
    }
}
