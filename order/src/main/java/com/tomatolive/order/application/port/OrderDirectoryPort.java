package com.tomatolive.order.application.port;

import com.tomatolive.common.domain.model.EntityId;

import java.util.Optional;

/**
 * Outbound port: read-only identity/ownership lookups across customer, restaurant, and rider tables.
 */
public interface OrderDirectoryPort {

    Optional<EntityId> findCustomerIdByUserId(EntityId userId);

    Optional<EntityId> findCustomerOwnerUserId(EntityId customerId);

    Optional<RestaurantSnapshot> findRestaurantById(EntityId restaurantId);

    Optional<EntityId> findActiveAssignedRiderUserId(EntityId orderId);

    record RestaurantSnapshot(EntityId id, EntityId ownerUserId, boolean open) {
    }
}
