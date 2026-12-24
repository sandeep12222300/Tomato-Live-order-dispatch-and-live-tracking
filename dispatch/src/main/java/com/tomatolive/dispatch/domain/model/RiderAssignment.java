package com.tomatolive.dispatch.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;
import java.util.Objects;

/**
 * Assignment of a rider to fulfill an order.
 * Database partial unique index enforces at most one ACTIVE or PICKED_UP assignment per order.
 */
public final class RiderAssignment {

    private final EntityId id;
    private final EntityId orderId;
    private final EntityId riderId;
    private final EntityId offerId;
    private final AssignmentStatus status;
    private final Instant assignedAt;
    private final Instant pickedUpAt;
    private final Instant completedAt;
    private final Instant createdAt;
    private final Instant updatedAt;

    public RiderAssignment(EntityId id,
                           EntityId orderId,
                           EntityId riderId,
                           EntityId offerId,
                           AssignmentStatus status,
                           Instant assignedAt,
                           Instant pickedUpAt,
                           Instant completedAt,
                           Instant createdAt,
                           Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.orderId = Objects.requireNonNull(orderId, "orderId must not be null");
        this.riderId = Objects.requireNonNull(riderId, "riderId must not be null");
        this.offerId = offerId;
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.assignedAt = Objects.requireNonNull(assignedAt, "assignedAt must not be null");
        if (pickedUpAt != null && pickedUpAt.isBefore(assignedAt)) {
            throw new IllegalArgumentException("pickedUpAt must not be before assignedAt");
        }
        if (completedAt != null && completedAt.isBefore(assignedAt)) {
            throw new IllegalArgumentException("completedAt must not be before assignedAt");
        }
        this.pickedUpAt = pickedUpAt;
        this.completedAt = completedAt;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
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

    public EntityId getOfferId() {
        return offerId;
    }

    public AssignmentStatus getStatus() {
        return status;
    }

    public Instant getAssignedAt() {
        return assignedAt;
    }

    public Instant getPickedUpAt() {
        return pickedUpAt;
    }

    public Instant getCompletedAt() {
        return completedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
