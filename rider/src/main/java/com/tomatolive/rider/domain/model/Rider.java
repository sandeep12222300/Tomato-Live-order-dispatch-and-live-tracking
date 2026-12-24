package com.tomatolive.rider.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;
import java.util.Objects;

/**
 * Rider profile aggregate root with validated positive delivery capacity.
 * Authentication credentials live on the separate User entity referenced by userId.
 */
public final class Rider {

    private final EntityId id;
    private final EntityId userId;
    private final String fullName;
    private final String phoneNumber;
    private final RiderStatus status;
    private final int maxCapacity;
    private final int activeOrderCount;
    private final Instant createdAt;
    private final Instant updatedAt;

    public Rider(EntityId id,
                 EntityId userId,
                 String fullName,
                 String phoneNumber,
                 RiderStatus status,
                 int maxCapacity,
                 int activeOrderCount,
                 Instant createdAt,
                 Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.userId = Objects.requireNonNull(userId, "userId must not be null");
        if (fullName == null || fullName.isBlank()) {
            throw new IllegalArgumentException("fullName must not be blank");
        }
        if (phoneNumber == null || phoneNumber.isBlank()) {
            throw new IllegalArgumentException("phoneNumber must not be blank");
        }
        if (maxCapacity <= 0) {
            throw new IllegalArgumentException("maxCapacity must be a positive integer");
        }
        if (activeOrderCount < 0 || activeOrderCount > maxCapacity) {
            throw new IllegalArgumentException("activeOrderCount must be between 0 and maxCapacity");
        }
        this.fullName = fullName.trim();
        this.phoneNumber = phoneNumber.trim();
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.maxCapacity = maxCapacity;
        this.activeOrderCount = activeOrderCount;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }

    public boolean hasCapacity() {
        return activeOrderCount < maxCapacity;
    }

    public EntityId getId() {
        return id;
    }

    public EntityId getUserId() {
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
