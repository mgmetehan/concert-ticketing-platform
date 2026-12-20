package com.concertticketing.gateway.controller;

import com.concertticketing.common.api.ApiResponse;
import com.concertticketing.common.exception.ValidationException;
import com.concertticketing.common.security.TokenSigner;
import com.concertticketing.gateway.config.GatewayProperties;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** IdP yerine geçen dev uç: yalnızca {@code local} ve {@code docker} profillerinde vardır. */
@Profile({"local", "docker"})
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private static final Pattern USER_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    private final TokenSigner signer;
    private final GatewayProperties properties;

    @PostMapping("/dev-token")
    public ResponseEntity<ApiResponse<Map<String, Object>>> devToken(
            @RequestParam String userId, @RequestParam(defaultValue = "true") boolean registered) {
        if (!USER_ID.matcher(userId).matches()) {
            throw new ValidationException("userId must match " + USER_ID.pattern());
        }
        Duration ttl = Duration.ofMinutes(properties.getDevTokenMinutes());
        String token = signer.sign(Map.of("sub", userId, "typ", "user", "reg", registered), ttl);
        return ResponseEntity.ok(ApiResponse.ok(Map.of("token", token, "expiresInSeconds", ttl.getSeconds())));
    }
}
