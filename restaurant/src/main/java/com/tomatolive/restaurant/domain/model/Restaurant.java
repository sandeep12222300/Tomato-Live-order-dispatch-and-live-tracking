package com.tomatolive.restaurant.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;
import java.util.Objects;

/**
 * Restaurant profile aggregate root.
 * Authentication credentials live on the separate User entity referenced by ownerUserId.
 */
public final class Restaurant {

    private final EntityId id;
    private final EntityId ownerUserId;
    private final String name;
    private final String address;
    private final String phoneNumber;
    private final boolean open;
    private final Instant createdAt;
    private final Instant updatedAt;

    public Restaurant(EntityId id,
                      EntityId ownerUserId,
                      String name,
                      String address,
                      String phoneNumber,
                      boolean open,
                      Instant createdAt,
                      Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.ownerUserId = Objects.requireNonNull(ownerUserId, "ownerUserId must not be null");
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        if (address == null || address.isBlank()) {
            throw new IllegalArgumentException("address must not be blank");
        }
        if (phoneNumber == null || phoneNumber.isBlank()) {
            throw new IllegalArgumentException("phoneNumber must not be blank");
        }
        this.name = name.trim();
        this.address = address.trim();
        this.phoneNumber = phoneNumber.trim();
        this.open = open;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }

    public EntityId getId() {
        return id;
    }

    public EntityId getOwnerUserId() {
        return ownerUserId;
    }

    public String getName() {
        return name;
    }

    public String getAddress() {
        return address;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }

    public boolean isOpen() {
        return open;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
