package com.tomatolive.dispatch.infrastructure.persistence;

import com.tomatolive.dispatch.domain.model.OfferStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA mapping for the {@code dispatch_offers} table.
 */
@Entity
@Table(name = "dispatch_offers",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_dispatch_offers_order_rider",
                columnNames = {"order_id", "rider_id"}))
public class DispatchOfferEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "rider_id", nullable = false)
    private UUID riderId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private OfferStatus status;

    @Column(name = "offered_at", nullable = false)
    private Instant offeredAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "responded_at")
    private Instant respondedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected DispatchOfferEntity() {
    }

    public DispatchOfferEntity(UUID id,
                               UUID orderId,
                               UUID riderId,
                               OfferStatus status,
                               Instant offeredAt,
                               Instant expiresAt,
                               Instant respondedAt,
                               Instant createdAt,
                               Instant updatedAt) {
        this.id = id;
        this.orderId = orderId;
        this.riderId = riderId;
        this.status = status;
        this.offeredAt = offeredAt;
        this.expiresAt = expiresAt;
        this.respondedAt = respondedAt;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getOrderId() {
        return orderId;
    }

    public UUID getRiderId() {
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
