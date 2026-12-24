package com.tomatolive.rider.infrastructure.persistence;

import com.tomatolive.rider.domain.model.RiderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA mapping for the {@code riders} table.
 */
@Entity
@Table(name = "riders")
public class RiderEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "user_id", nullable = false, unique = true)
    private UUID userId;

    @Column(name = "full_name", nullable = false, length = 150)
    private String fullName;

    @Column(name = "phone_number", nullable = false, unique = true, length = 32)
    private String phoneNumber;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private RiderStatus status;

    @Column(name = "max_capacity", nullable = false)
    private int maxCapacity;

    @Column(name = "active_order_count", nullable = false)
    private int activeOrderCount;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected RiderEntity() {
    }

    public RiderEntity(UUID id,
                       UUID userId,
                       String fullName,
                       String phoneNumber,
                       RiderStatus status,
                       int maxCapacity,
                       int activeOrderCount,
                       Instant createdAt,
                       Instant updatedAt) {
        this.id = id;
        this.userId = userId;
        this.fullName = fullName;
        this.phoneNumber = phoneNumber;
        this.status = status;
        this.maxCapacity = maxCapacity;
        this.activeOrderCount = activeOrderCount;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getFullName() {
        return fullName;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public RiderStatus getStatus() {
        return status;
    }

    public int getMaxCapacity() {
        return maxCapacity;
    }

    public int getActiveOrderCount() {
        return activeOrderCount;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
