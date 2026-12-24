package com.tomatolive.order.application.service;

import com.tomatolive.order.domain.model.Order;
import com.tomatolive.order.domain.model.OrderItem;
import com.tomatolive.order.domain.model.OrderStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Immutable API response DTO for an order.
 * Always includes {@code id}, {@code status}, and server-calculated {@code total}.
 */
public record OrderResponse(
        String id,
        String customerId,
        String restaurantId,
        OrderStatus status,
        String deliveryAddress,
        String currency,
        List<OrderItemResponse> items,
        BigDecimal subtotal,
        BigDecimal deliveryFee,
        BigDecimal tax,
        BigDecimal total,
        Instant placedAt,
        Instant updatedAt) {

    public static OrderResponse from(Order order) {
        List<OrderItemResponse> itemResponses = order.getItems().stream()
                .map(OrderItemResponse::from)
                .toList();
        return new OrderResponse(
                order.getId().toString(),
                order.getCustomerId().toString(),
                order.getRestaurantId().toString(),
                order.getStatus(),
                order.getDeliveryAddress(),
                order.getCurrency(),
                itemResponses,
                order.getSubtotalAmount(),
                order.getDeliveryFee(),
                order.getTaxAmount(),
                order.getTotalAmount(),
                order.getPlacedAt(),
                order.getUpdatedAt());
    }

    public record OrderItemResponse(
            String menuItemId,
            String name,
            int quantity,
            BigDecimal unitPrice,
            BigDecimal lineTotal) {

        static OrderItemResponse from(OrderItem item) {
            return new OrderItemResponse(
                    item.menuItemId(),
                    item.name(),
                    item.quantity(),
                    item.unitPrice(),
                    item.lineTotal());
        }
    }
}
