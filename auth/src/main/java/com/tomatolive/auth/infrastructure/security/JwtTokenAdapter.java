package com.tomatolive.auth.infrastructure.security;

import com.tomatolive.auth.application.port.TokenPort;
import com.tomatolive.auth.domain.model.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

/**
 * JWT-based implementation of {@link TokenPort}.
 * Secret and TTL are injected from application.yml — never hardcoded.
 */
@Component
public class JwtTokenAdapter implements TokenPort {

    private static final String CLAIM_ROLE = "role";

    private final SecretKey signingKey;
    private final long tokenTtlSeconds;

    public JwtTokenAdapter(
            @Value("${tomatolive.security.jwt.secret}") String secret,
            @Value("${tomatolive.security.jwt.ttl-seconds}") long tokenTtlSeconds) {
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.tokenTtlSeconds = tokenTtlSeconds;
    }

    @Override
    public String generateToken(String subject, Role role) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(subject)
                .claim(CLAIM_ROLE, role.name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(tokenTtlSeconds)))
                .signWith(signingKey)
                .compact();
    }

    @Override
    public String extractSubject(String token) {
        return parseClaims(token).getSubject();
    }

    @Override
    public Role extractRole(String token) {
        String roleName = parseClaims(token).get(CLAIM_ROLE, String.class);
        return Role.valueOf(roleName);
    }

    @Override
    public boolean isTokenValid(String token) {
        try {
            parseClaims(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    private Claims parseClaims(String token) {
        return Jwts.parser()
                .verifyWith(signingKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
