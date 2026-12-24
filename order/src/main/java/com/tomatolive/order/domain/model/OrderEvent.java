package com.tomatolive.order.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;
import java.util.Objects;

/**
 * Append-only audit record capturing an order status transition.
 */
public record OrderEvent(
        EntityId id,
        EntityId orderId,
        OrderStatus fromStatus,
        OrderStatus toStatus,
        EntityId actorUserId,
        String reason,
        String payload,
        Instant occurredAt) {

    public OrderEvent {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(orderId, "orderId must not be null");
        Objects.requireNonNull(toStatus, "toStatus must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }
}
