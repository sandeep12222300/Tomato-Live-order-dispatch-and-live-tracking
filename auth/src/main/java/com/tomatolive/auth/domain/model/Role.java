package com.tomatolive.auth.domain.model;

/**
 * Platform roles used for role-based access control.
 */
public enum Role {
    CUSTOMER,
    RESTAURANT,
    RIDER,
    ADMIN;

    public boolean isPrivileged() {
        return this == ADMIN;
    }
}
