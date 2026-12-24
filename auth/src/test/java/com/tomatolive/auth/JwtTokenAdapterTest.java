package com.tomatolive.auth;

import com.tomatolive.auth.application.port.TokenClaims;
import com.tomatolive.auth.application.port.TokenVerificationException;
import com.tomatolive.auth.domain.model.Role;
import com.tomatolive.auth.domain.model.User;
import com.tomatolive.auth.infrastructure.security.JwtTokenAdapter;
import com.tomatolive.common.domain.model.EntityId;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtTokenAdapterTest {

    private static final String SECRET =
            "test-secret-key-that-is-long-enough-for-hmac-sha256-algorithm";
    private static final String ISSUER = "tomatolive";
    private static final long TTL = 3600L;
    private static final Instant BASE_TIME = Instant.parse("2026-12-24T07:00:00Z");

    private final Clock fixedClock = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
    private final JwtTokenAdapter adapter = new JwtTokenAdapter(SECRET, TTL, ISSUER, fixedClock);

    private User sampleUser(Role role) {
        return new User(EntityId.generate(), "user@example.com", "hashed", role, true, BASE_TIME, BASE_TIME);
    }

    @Test
    void generatedTokenRoundTripsClaims() {
        User user = sampleUser(Role.RIDER);
        String token = adapter.generateAccessToken(user);

        TokenClaims claims = adapter.verifyAndExtract(token);
        assertThat(claims.userId()).isEqualTo(user.getId());
        assertThat(claims.email()).isEqualTo("user@example.com");
        assertThat(claims.role()).isEqualTo(Role.RIDER);
        assertThat(claims.expiresAt()).isEqualTo(BASE_TIME.plusSeconds(TTL));
    }

    @Test
    void expiredTokenThrowsExpiredException() {
        User user = sampleUser(Role.CUSTOMER);
        String token = adapter.generateAccessToken(user);

        Clock futureClock = Clock.fixed(BASE_TIME.plusSeconds(TTL + 10), ZoneOffset.UTC);
        JwtTokenAdapter futureAdapter = new JwtTokenAdapter(SECRET, TTL, ISSUER, futureClock);

        assertThatThrownBy(() -> futureAdapter.verifyAndExtract(token))
                .isInstanceOf(TokenVerificationException.class)
                .satisfies(ex -> assertThat(((TokenVerificationException) ex).isExpired()).isTrue());
    }

    @Test
    void tamperedTokenAndWrongIssuerAreRejected() {
        User user = sampleUser(Role.ADMIN);
        String token = adapter.generateAccessToken(user);

        assertThatThrownBy(() -> adapter.verifyAndExtract(token + "tampered"))
                .isInstanceOf(TokenVerificationException.class)
                .satisfies(ex -> assertThat(((TokenVerificationException) ex).isExpired()).isFalse());

        JwtTokenAdapter otherIssuer = new JwtTokenAdapter(SECRET, TTL, "other-issuer", fixedClock);
        assertThatThrownBy(() -> otherIssuer.verifyAndExtract(token))
                .isInstanceOf(TokenVerificationException.class);
    }

    @Test
    void shortSecretOrNonPositiveTtlRejected() {
        assertThatThrownBy(() -> new JwtTokenAdapter("too-short", TTL, ISSUER, fixedClock))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new JwtTokenAdapter(SECRET, 0, ISSUER, fixedClock))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
