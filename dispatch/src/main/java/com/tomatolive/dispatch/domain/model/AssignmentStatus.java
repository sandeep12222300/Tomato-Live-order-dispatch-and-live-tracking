package com.tomatolive.dispatch.domain.model;

/**
 * Lifecycle status for rider-to-order assignments.
 * ACTIVE and PICKED_UP represent active assignments (at most one per order).
 */
public enum AssignmentStatus {
    ACTIVE,
    PICKED_UP,
    COMPLETED,
    CANCELLED,
    FAILED;

    public boolean isActive() {
        return this == ACTIVE || this == PICKED_UP;
    }
}
