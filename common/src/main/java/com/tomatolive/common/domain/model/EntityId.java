package com.tomatolive.common.domain.model;

import java.util.UUID;

/**
 * Base identity type for all domain aggregates.
 * Using a record ensures immutability and value-based equality.
 */
public record EntityId(UUID value) {

    public EntityId {
        if (value == null) {
            throw new IllegalArgumentException("EntityId value must not be null");
        }
    }

    public static EntityId generate() {
        return new EntityId(UUID.randomUUID());
    }

    public static EntityId of(String uuid) {
        return new EntityId(UUID.fromString(uuid));
    }

    public static EntityId of(UUID uuid) {
        return new EntityId(uuid);
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
