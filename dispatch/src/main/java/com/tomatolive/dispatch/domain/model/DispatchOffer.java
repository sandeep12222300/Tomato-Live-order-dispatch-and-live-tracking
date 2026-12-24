package com.tomatolive.dispatch.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;
import java.util.Objects;

/**
 * Dispatch offer sent to a specific rider for a specific order.
 * Uniqueness on (orderId, riderId) prevents duplicate offers.
 */
public final class DispatchOffer {

    private final EntityId id;
    private final EntityId orderId;
    private final EntityId riderId;
    private final OfferStatus status;
    private final Instant offeredAt;
    private final Instant expiresAt;
    private final Instant respondedAt;
    private final Instant createdAt;
    private final Instant updatedAt;

    public DispatchOffer(EntityId id,
                         EntityId orderId,
                         EntityId riderId,
                         OfferStatus status,
                         Instant offeredAt,
                         Instant expiresAt,
                         Instant respondedAt,
                         Instant createdAt,
                         Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.orderId = Objects.requireNonNull(orderId, "orderId must not be null");
        this.riderId = Objects.requireNonNull(riderId, "riderId must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.offeredAt = Objects.requireNonNull(offeredAt, "offeredAt must not be null");
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        if (!expiresAt.isAfter(offeredAt)) {
            throw new IllegalArgumentException("expiresAt must be after offeredAt");
        }
        if (respondedAt != null && respondedAt.isBefore(offeredAt)) {
            throw new IllegalArgumentException("respondedAt must not be before offeredAt");
        }
        this.respondedAt = respondedAt;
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

    public OfferStatus getStatus() {
        return status;
    }

    public Instant getOfferedAt() {
        return offeredAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getRespondedAt() {
        return respondedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
