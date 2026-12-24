package com.tomatolive.auth;

import com.tomatolive.auth.infrastructure.security.JwtTokenAdapter;
import com.tomatolive.auth.domain.model.Role;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JwtTokenAdapterTest {

    private static final String SECRET =
            "test-secret-key-that-is-long-enough-for-hmac-sha256-algorithm";
    private static final long TTL = 3600L;

    private final JwtTokenAdapter adapter = new JwtTokenAdapter(SECRET, TTL);

    @Test
    void generatedTokenIsValid() {
        String token = adapter.generateToken("user@example.com", Role.CUSTOMER);
        assertThat(adapter.isTokenValid(token)).isTrue();
    }

    @Test
    void subjectRoundTrips() {
        String token = adapter.generateToken("user@example.com", Role.RIDER);
        assertThat(adapter.extractSubject(token)).isEqualTo("user@example.com");
    }

    @Test
    void roleRoundTrips() {
        String token = adapter.generateToken("user@example.com", Role.ADMIN);
        assertThat(adapter.extractRole(token)).isEqualTo(Role.ADMIN);
    }

    @Test
    void tamperedTokenIsInvalid() {
        String token = adapter.generateToken("user@example.com", Role.CUSTOMER);
        assertThat(adapter.isTokenValid(token + "tampered")).isFalse();
    }
}
