package com.concertticketing.common.security;

import com.concertticketing.common.exception.UnauthorizedException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * HS256 imzalı, standart JWT biçiminde token. {@code kid} ile anahtar döndürme:
 * imzalama etkin anahtarla, doğrulama haritadaki tüm anahtarlarla yapılır; haritadan çıkarılan kid reddedilir.
 */
public class TokenSigner {

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64D = Base64.getUrlDecoder();
    private static final TypeReference<Map<String, Object>> CLAIMS = new TypeReference<>() { };

    private final Map<String, byte[]> keys;
    private final String activeKid;
    private final Clock clock;
    private final JsonMapper mapper = JsonMapper.builder().build();

    public TokenSigner(Map<String, byte[]> keys, String activeKid, Clock clock) {
        if (!keys.containsKey(activeKid)) {
            throw new IllegalArgumentException("active kid not in keys: " + activeKid);
        }
        this.keys = Map.copyOf(keys);
        this.activeKid = activeKid;
        this.clock = clock;
    }

    public String sign(Map<String, Object> claims, Duration ttl) {
        long now = clock.instant().getEpochSecond();
        Map<String, Object> payload = new LinkedHashMap<>(claims);
        payload.put("iat", now);
        payload.put("exp", now + ttl.getSeconds());
        String header = B64.encodeToString(json(Map.of("alg", "HS256", "typ", "JWT", "kid", activeKid)));
        String body = B64.encodeToString(json(payload));
        return header + "." + body + "." + B64.encodeToString(hmac(keys.get(activeKid), header + "." + body));
    }

    /** Geçerliyse claim'leri döner (iat/exp dahil); aksi halde {@link UnauthorizedException}. */
    public Map<String, Object> verify(String token) {
        try {
            String[] parts = token == null ? new String[0] : token.split("\\.", -1);
            if (parts.length != 3) {
                throw new UnauthorizedException("Malformed token");
            }
            Map<String, Object> header = mapper.readValue(B64D.decode(parts[0]), CLAIMS);
            byte[] key = keys.get(String.valueOf(header.get("kid")));
            if (key == null || !"HS256".equals(header.get("alg"))) {
                throw new UnauthorizedException("Unknown key id");
            }
            byte[] expected = hmac(key, parts[0] + "." + parts[1]);
            if (!MessageDigest.isEqual(expected, B64D.decode(parts[2]))) {
                throw new UnauthorizedException("Invalid signature");
            }
            Map<String, Object> claims = mapper.readValue(B64D.decode(parts[1]), CLAIMS);
            Object exp = claims.get("exp");
            if (!(exp instanceof Number n) || n.longValue() <= clock.instant().getEpochSecond()) {
                throw new UnauthorizedException("Token expired");
            }
            return Map.copyOf(claims);
        } catch (IllegalArgumentException | tools.jackson.core.JacksonException e) {
            throw new UnauthorizedException("Malformed token");
        }
    }

    private byte[] json(Object value) {
        return mapper.writeValueAsBytes(value);
    }

    private static byte[] hmac(byte[] key, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }
}
