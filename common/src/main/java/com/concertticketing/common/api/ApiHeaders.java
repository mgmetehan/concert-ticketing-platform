package com.concertticketing.common.api;

public final class ApiHeaders {

    /** Gateway'in JWT'den enjekte ettiği kullanıcı kimliği. */
    public static final String USER_ID = "X-User-Id";
    /** Gateway'den geçmeyen /internal/** uçlarının koruması. */
    public static final String INTERNAL_TOKEN = "X-Internal-Token";
    public static final String DEVICE_ID = "X-Device-Id";

    private ApiHeaders() {
    }
}
