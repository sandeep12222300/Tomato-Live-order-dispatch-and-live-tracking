package com.tomatolive.tracking.domain.model;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable tracking event published over Redis Pub/Sub and delivered to SSE clients.
 */
public record TrackingEvent(
        String eventId,
        String orderId,
        TrackingEventType type,
        Map<String, Object> data,
        Instant timestamp) {

    public TrackingEvent {
        if (eventId == null || eventId.isBlank()) {
            throw new IllegalArgumentException("eventId must not be blank");
        }
        if (orderId == null || orderId.isBlank()) {
            throw new IllegalArgumentException("orderId must not be blank");
        }
        Objects.requireNonNull(type, "type must not be null");
        data = data == null ? Map.of() : Map.copyOf(data);
        Objects.requireNonNull(timestamp, "timestamp must not be null");
    }
}
