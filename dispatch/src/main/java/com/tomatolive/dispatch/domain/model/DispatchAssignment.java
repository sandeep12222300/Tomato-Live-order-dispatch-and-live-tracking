package com.tomatolive.dispatch.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;

/**
 * Dispatch assignment aggregate root.
 * Represents the assignment of a rider to an order.
 */
public final class DispatchAssignment {

    private final EntityId id;
    private final EntityId orderId;
    private final EntityId riderId;
    private final DispatchStatus status;
    private final Instant assignedAt;

    public DispatchAssignment(EntityId id,
                              EntityId orderId,
                              EntityId riderId,
                              DispatchStatus status,
                              Instant assignedAt) {
        this.id = id;
        this.orderId = orderId;
        this.riderId = riderId;
        this.status = status;
        this.assignedAt = assignedAt;
    }

    public EntityId getId() {
        return id;
    }

    public EntityId getOrderId() {
        return orderId;
    }

    public EntityId getRiderId() {
        return riderId;
    }

    public DispatchStatus getStatus() {
        return status;
    }

    public Instant getAssignedAt() {
        return assignedAt;
    }
}
