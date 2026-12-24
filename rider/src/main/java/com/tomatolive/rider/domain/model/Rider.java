package com.tomatolive.rider.domain.model;

import com.tomatolive.common.domain.model.EntityId;

/**
 * Rider aggregate root.
 */
public final class Rider {

    private final EntityId id;
    private final String fullName;
    private final String phoneNumber;
    private final RiderStatus status;

    public Rider(EntityId id, String fullName, String phoneNumber, RiderStatus status) {
        this.id = id;
        this.fullName = fullName;
        this.phoneNumber = phoneNumber;
        this.status = status;
    }

    public EntityId getId() {
        return id;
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
}
