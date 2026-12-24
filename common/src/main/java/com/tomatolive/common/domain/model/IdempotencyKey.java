package com.tomatolive.common.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Domain representation of an API idempotency record.
 */
public record IdempotencyKey(
        EntityId id,
        String scope,
        String keyValue,
        String requestHash,
        Integer responseStatus,
        String responseBody,
        Instant createdAt,
        Instant expiresAt) {

    public IdempotencyKey {
        Objects.requireNonNull(id, "id must not be null");
        requireNotBlank(scope, "scope");
        requireNotBlank(keyValue, "keyValue");
        requireNotBlank(requestHash, "requestHash");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        if (responseStatus != null && (responseStatus < 100 || responseStatus > 599)) {
            throw new IllegalArgumentException("responseStatus must be a valid HTTP status code");
        }
        if (!expiresAt.isAfter(createdAt)) {
            throw new IllegalArgumentException("expiresAt must be after createdAt");
        }
    }

    private static void requireNotBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
    }
}
