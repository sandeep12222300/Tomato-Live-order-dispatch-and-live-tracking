package com.tomatolive.order.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Order aggregate root.
 */
public final class Order {

    private final EntityId id;
    private final EntityId customerId;
    private final EntityId restaurantId;
    private final List<OrderItem> items;
    private final BigDecimal totalAmount;
    private final OrderStatus status;
    private final Instant placedAt;

    public Order(EntityId id,
                 EntityId customerId,
                 EntityId restaurantId,
                 List<OrderItem> items,
                 BigDecimal totalAmount,
                 OrderStatus status,
                 Instant placedAt) {
        this.id = id;
        this.customerId = customerId;
        this.restaurantId = restaurantId;
        this.items = List.copyOf(items);
        this.totalAmount = totalAmount;
        this.status = status;
        this.placedAt = placedAt;
    }

    public EntityId getId() {
        return id;
    }

    public EntityId getCustomerId() {
        return customerId;
    }

    public EntityId getRestaurantId() {
        return restaurantId;
    }

    public List<OrderItem> getItems() {
        return items;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public Instant getPlacedAt() {
        return placedAt;
    }
}
