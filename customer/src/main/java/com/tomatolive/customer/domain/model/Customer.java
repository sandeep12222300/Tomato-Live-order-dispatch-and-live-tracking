package com.tomatolive.customer.domain.model;

import com.tomatolive.common.domain.model.EntityId;

/**
 * Customer aggregate root.
 * Immutable snapshot — mutations produce new instances.
 */
public final class Customer {

    private final EntityId id;
    private final String email;
    private final String fullName;
    private final String phoneNumber;

    public Customer(EntityId id, String email, String fullName, String phoneNumber) {
        this.id = id;
        this.email = email;
        this.fullName = fullName;
        this.phoneNumber = phoneNumber;
    }

    public EntityId getId() {
        return id;
    }

    public String getEmail() {
        return email;
    }

    public String getFullName() {
        return fullName;
    }

    public String getPhoneNumber() {
        return phoneNumber;
    }
}
