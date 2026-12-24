package com.tomatolive.order.domain.model;

/**
 * Controlled lifecycle states for orders.
 * Primary flow: PLACED -> ACCEPTED -> READY -> PICKED_UP -> DELIVERED.
 * ASSIGNED is an internal dispatch state.
 */
public enum OrderStatus {
    PLACED,
    ACCEPTED,
    READY,
    ASSIGNED,
    PICKED_UP,
    DELIVERED,
    CANCELLED;

    public boolean isTerminal() {
        return this == DELIVERED || this == CANCELLED;
    }

    public boolean isInternalOnly() {
        return this == ASSIGNED;
    }
}
