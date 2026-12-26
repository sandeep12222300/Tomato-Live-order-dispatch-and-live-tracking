package com.tomatolive.order.application.service;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.order.domain.model.OrderStatus;

import java.math.BigDecimal;
import java.util.List;

/**
 * Application commands for order creation and status transitions.
 */
public final class OrderCommands {

    private OrderCommands() {
    }

    public record CreateOrderCommand(
            EntityId restaurantId,
            String deliveryAddress,
            String currency,
            List<OrderItemInput> items,
            Double deliveryLatitude,
            Double deliveryLongitude) {

        public CreateOrderCommand(EntityId restaurantId,
                                  String deliveryAddress,
                                  String currency,
                                  List<OrderItemInput> items) {
            this(restaurantId, deliveryAddress, currency, items, null, null);
        }
    }

    public record OrderItemInput(
            String menuItemId,
            String name,
            int quantity,
            BigDecimal unitPrice) {
    }

    public record TransitionOrderCommand(
            OrderStatus targetStatus,
            String reason) {
    }

    public record CommandOutcome(OrderResponse response, boolean replayed) {
    }
}
