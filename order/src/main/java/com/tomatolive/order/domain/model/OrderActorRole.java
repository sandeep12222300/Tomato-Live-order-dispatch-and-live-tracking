package com.tomatolive.order.domain.model;

/**
 * Order-module actor roles kept independent of the auth module.
 */
public enum OrderActorRole {
    CUSTOMER,
    RESTAURANT,
    RIDER,
    ADMIN
}
