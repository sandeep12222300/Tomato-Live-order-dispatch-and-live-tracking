package com.tomatolive.restaurant.domain.model;

import com.tomatolive.common.domain.model.EntityId;

/**
 * Restaurant aggregate root.
 */
public final class Restaurant {

    private final EntityId id;
    private final String name;
    private final String address;
    private final boolean open;

    public Restaurant(EntityId id, String name, String address, boolean open) {
        this.id = id;
        this.name = name;
        this.address = address;
        this.open = open;
    }

    public EntityId getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getAddress() {
        return address;
    }

    public boolean isOpen() {
        return open;
    }
}
