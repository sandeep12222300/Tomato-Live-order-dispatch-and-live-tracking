package com.tomatolive.auth.infrastructure.security;

import com.tomatolive.auth.application.port.TokenClaims;
import com.tomatolive.auth.application.port.TokenPort;
import com.tomatolive.auth.application.port.TokenVerificationException;
import com.tomatolive.auth.domain.model.Role;
import com.tomatolive.auth.domain.model.User;
import com.tomatolive.common.domain.model.EntityId;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * JJWT-based implementation of {@link TokenPort}.
 * Signing secret, issuer, and TTL are injected from centralized configuration — never hardcoded.
 */
@Component
public class JwtTokenAdapter implements TokenPort {

    private static final int MIN_SECRET_BYTES = 32;
    private static final String CLAIM_EMAIL = "email";
    private static final String CLAIM_ROLE = "role";

    private final SecretKey signingKey;
    private final long tokenTtlSeconds;
    private final String issuer;
    private final Clock clock;

    @Autowired
    public JwtTokenAdapter(
            @Value("${tomatolive.security.jwt.secret}") String secret,
            @Value("${tomatolive.security.jwt.ttl-seconds}") long tokenTtlSeconds,
            @Value("${tomatolive.security.jwt.issuer:tomatolive}") String issuer) {
        this(secret, tokenTtlSeconds, issuer, Clock.systemUTC());
    }

    public JwtTokenAdapter(String secret, long tokenTtlSeconds, String issuer, Clock clock) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException("JWT secret must be at least 32 UTF-8 bytes");
        }
        if (tokenTtlSeconds <= 0) {
            throw new IllegalArgumentException("JWT TTL must be positive");
        }
        if (issuer == null || issuer.isBlank()) {
            throw new IllegalArgumentException("JWT issuer must not be blank");
        }
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.tokenTtlSeconds = tokenTtlSeconds;
        this.issuer = issuer;
        this.clock = clock;
    }

    @Override
    public String generateAccessToken(User user) {
        Instant now = clock.instant();
        Instant expiresAt = now.plusSeconds(tokenTtlSeconds);
        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .issuer(issuer)
                .subject(user.getId().toString())
                .claim(CLAIM_EMAIL, user.getEmail())
                .claim(CLAIM_ROLE, user.getRole().name())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(signingKey)
                .compact();
    }

    @Override
    public TokenClaims verifyAndExtract(String token) {
        if (token == null || token.isBlank()) {
            throw new TokenVerificationException("Missing authentication token", false);
        }
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(signingKey)
                    .requireIssuer(issuer)
                    .clock(() -> Date.from(clock.instant()))
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            String subject = claims.getSubject();
            String email = claims.get(CLAIM_EMAIL, String.class);
            String roleName = claims.get(CLAIM_ROLE, String.class);
            Date issuedAt = claims.getIssuedAt();
            Date expiration = claims.getExpiration();

            if (subject == null || email == null || email.isBlank()
                    || roleName == null || issuedAt == null || expiration == null) {
                throw new TokenVerificationException("Invalid authentication token claims", false);
            }

            return new TokenClaims(
                    EntityId.of(subject),
                    email,
                    Role.valueOf(roleName),
                    issuedAt.toInstant(),
                    expiration.toInstant());
        } catch (ExpiredJwtException ex) {
            throw new TokenVerificationException("Authentication token has expired", true);
        } catch (TokenVerificationException ex) {
            throw ex;
        } catch (JwtException | IllegalArgumentException ex) {
            throw new TokenVerificationException("Invalid authentication token", false);
        }
    }

    @Override
    public long getTokenTtlSeconds() {
        return tokenTtlSeconds;
    }
}
