package com.concertticketing.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.concertticketing.common.exception.UnauthorizedException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TokenSignerTest {

    private static final byte[] K1 = "key-one-key-one-key-one-key-one!".getBytes();
    private static final byte[] K2 = "key-two-key-two-key-two-key-two!".getBytes();
    private static final Instant T0 = Instant.parse("2026-12-20T20:00:00Z");

    private final Clock clock = Clock.fixed(T0, ZoneOffset.UTC);
    private final TokenSigner signer = new TokenSigner(Map.of("k1", K1), "k1", clock);

    @Test
    void validTokenReturnsClaims() {
        String token = signer.sign(Map.of("userId", "u1"), Duration.ofMinutes(15));
        assertThat(signer.verify(token)).containsEntry("userId", "u1").containsKey("exp");
    }

    @Test
    void tamperedPayloadIsRejected() {
        String[] p = signer.sign(Map.of("userId", "u1"), Duration.ofMinutes(15)).split("\\.");
        String forged = signer.sign(Map.of("userId", "admin"), Duration.ofMinutes(15)).split("\\.")[1];
        assertThatThrownBy(() -> signer.verify(p[0] + "." + forged + "." + p[2]))
                .isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void wrongSignatureIsRejected() {
        TokenSigner other = new TokenSigner(Map.of("k1", K2), "k1", clock);
        String token = other.sign(Map.of("userId", "u1"), Duration.ofMinutes(15));
        assertThatThrownBy(() -> signer.verify(token)).isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void expiredTokenIsRejected() {
        String token = signer.sign(Map.of("userId", "u1"), Duration.ofMinutes(15));
        Clock later = Clock.fixed(T0.plus(Duration.ofMinutes(16)), ZoneOffset.UTC);
        TokenSigner lateSigner = new TokenSigner(Map.of("k1", K1), "k1", later);
        assertThatThrownBy(() -> lateSigner.verify(token))
                .isInstanceOf(UnauthorizedException.class).hasMessageContaining("expired");
    }

    @Test
    void rotationKeepsOldKidValidUntilRemoved() {
        String oldToken = signer.sign(Map.of("userId", "u1"), Duration.ofMinutes(15));

        TokenSigner rotated = new TokenSigner(Map.of("k1", K1, "k2", K2), "k2", clock);
        assertThat(rotated.verify(oldToken)).containsEntry("userId", "u1");
        assertThat(rotated.verify(rotated.sign(Map.of("userId", "u2"), Duration.ofMinutes(1))))
                .containsEntry("userId", "u2");

        TokenSigner retired = new TokenSigner(Map.of("k2", K2), "k2", clock);
        assertThatThrownBy(() -> retired.verify(oldToken)).isInstanceOf(UnauthorizedException.class);
    }

    @Test
    void garbageIsRejected() {
        assertThatThrownBy(() -> signer.verify("not-a-token")).isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> signer.verify(null)).isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> signer.verify("a.b.c")).isInstanceOf(UnauthorizedException.class);
    }
}
