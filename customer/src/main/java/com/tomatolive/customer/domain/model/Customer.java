package com.tomatolive.customer.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;
import java.util.Objects;

/**
 * Customer profile aggregate root.
 * Authentication credentials live on the separate User entity.
 */
public final class Customer {

    private final EntityId id;
    private final EntityId userId;
    private final String fullName;
    private final String phoneNumber;
    private final String defaultDeliveryAddress;
    private final Instant createdAt;
    private final Instant updatedAt;

    public Customer(EntityId id,
                    EntityId userId,
                    String fullName,
                    String phoneNumber,
                    String defaultDeliveryAddress,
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
        this.fullName = fullName.trim();
        this.phoneNumber = phoneNumber.trim();
        this.defaultDeliveryAddress = defaultDeliveryAddress;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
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

    public String getDefaultDeliveryAddress() {
        return defaultDeliveryAddress;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
