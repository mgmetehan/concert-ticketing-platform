package com.concertticketing.common.web;

import com.concertticketing.common.api.ApiHeaders;
import com.concertticketing.common.exception.UnauthorizedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.web.servlet.HandlerInterceptor;

/** /internal/** uçlarını {@code X-Internal-Token} ile korur (bu uçlar gateway ve edge'den geçmez). */
public class InternalTokenInterceptor implements HandlerInterceptor {

    private final byte[] expected;

    public InternalTokenInterceptor(String token) {
        this.expected = token.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String given = request.getHeader(ApiHeaders.INTERNAL_TOKEN);
        if (given == null || !MessageDigest.isEqual(expected, given.getBytes(StandardCharsets.UTF_8))) {
            throw new UnauthorizedException("Invalid internal token");
        }
        return true;
    }
}
