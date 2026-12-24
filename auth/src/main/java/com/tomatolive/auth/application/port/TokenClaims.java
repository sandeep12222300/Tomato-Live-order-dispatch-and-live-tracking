package com.tomatolive.auth.application.port;

import com.tomatolive.auth.domain.model.Role;
import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;

/**
 * Verified claims extracted from an access token.
 */
public record TokenClaims(
        EntityId userId,
        String email,
        Role role,
        Instant issuedAt,
        Instant expiresAt) {
}
