package com.tomatolive.common.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Domain representation of a transactional outbox event.
 */
public record OutboxEvent(
        EntityId id,
        String aggregateType,
        EntityId aggregateId,
        String eventType,
        String payload,
        OutboxStatus status,
        int retryCount,
        Instant createdAt,
        Instant publishedAt) {

    public OutboxEvent {
        Objects.requireNonNull(id, "id must not be null");
        requireNotBlank(aggregateType, "aggregateType");
        Objects.requireNonNull(aggregateId, "aggregateId must not be null");
        requireNotBlank(eventType, "eventType");
        requireNotBlank(payload, "payload");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(createdAt, "createdAt must not be null");
        if (retryCount < 0) {
            throw new IllegalArgumentException("retryCount must not be negative");
        }
        if (status == OutboxStatus.PUBLISHED && publishedAt == null) {
            throw new IllegalArgumentException("publishedAt is required when status is PUBLISHED");
        }
        if (status != OutboxStatus.PUBLISHED && publishedAt != null) {
            throw new IllegalArgumentException("publishedAt must be null unless status is PUBLISHED");
        }
    }

    private static void requireNotBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
    }
}
