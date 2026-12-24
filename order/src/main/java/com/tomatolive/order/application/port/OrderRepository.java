package com.tomatolive.order.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.order.domain.model.Order;
import com.tomatolive.order.domain.model.OrderStatus;

import java.util.List;
import java.util.Optional;

/**
 * Outbound port: order persistence.
 */
public interface OrderRepository {

    Order save(Order order);

    Optional<Order> findById(EntityId id);

    List<Order> findByCustomerId(EntityId customerId);

    List<Order> findByRestaurantIdAndStatus(EntityId restaurantId, OrderStatus status);
}
