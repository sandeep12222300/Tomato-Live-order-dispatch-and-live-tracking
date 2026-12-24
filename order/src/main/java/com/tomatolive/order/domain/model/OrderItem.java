package com.tomatolive.order.domain.model;

import java.math.BigDecimal;

/**
 * Value object representing a single line item within an order.
 */
public record OrderItem(String menuItemId, String name, int quantity, BigDecimal unitPrice) {

    public OrderItem {
        if (quantity <= 0) {
            throw new IllegalArgumentException("Quantity must be positive");
        }
        if (unitPrice.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException("Unit price must not be negative");
        }
    }

    public BigDecimal lineTotal() {
        return unitPrice.multiply(BigDecimal.valueOf(quantity));
    }
}
