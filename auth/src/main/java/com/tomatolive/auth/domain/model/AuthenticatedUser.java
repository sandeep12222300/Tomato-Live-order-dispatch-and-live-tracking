package com.tomatolive.auth.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.util.Objects;

/**
 * Immutable identity derived exclusively from a verified JWT access token.
 */
public record AuthenticatedUser(EntityId userId, String email, Role role) {

    public AuthenticatedUser {
        Objects.requireNonNull(userId, "userId must not be null");
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("email must not be blank");
        }
        Objects.requireNonNull(role, "role must not be null");
    }
}
