package com.tomatolive.payment.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;
import java.util.Objects;

/**
 * Record of a processed payment-provider webhook event for deduplication.
 */
public record ProcessedWebhook(
        EntityId id,
        String provider,
        String externalEventId,
        String eventType,
        String payloadHash,
        Instant processedAt) {

    public ProcessedWebhook {
        Objects.requireNonNull(id, "id must not be null");
        requireNotBlank(provider, "provider");
        requireNotBlank(externalEventId, "externalEventId");
        requireNotBlank(eventType, "eventType");
        requireNotBlank(payloadHash, "payloadHash");
        Objects.requireNonNull(processedAt, "processedAt must not be null");
    }

    private static void requireNotBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
    }
}
