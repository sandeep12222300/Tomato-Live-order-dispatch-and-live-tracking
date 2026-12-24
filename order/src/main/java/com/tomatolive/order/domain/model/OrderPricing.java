package com.tomatolive.order.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

/**
 * Server-side pricing calculator ensuring client-supplied totals are never trusted.
 */
public final class OrderPricing {

    private static final BigDecimal FLAT_DELIVERY_FEE = new BigDecimal("30.00");
    private static final BigDecimal TAX_RATE = new BigDecimal("0.05");

    private OrderPricing() {
    }

    public static PricingBreakdown calculate(List<OrderItem> items) {
        Objects.requireNonNull(items, "items must not be null");
        if (items.isEmpty()) {
            throw new IllegalArgumentException("order must contain at least one item");
        }
        BigDecimal subtotal = items.stream()
                .map(OrderItem::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal deliveryFee = FLAT_DELIVERY_FEE;
        BigDecimal tax = subtotal.multiply(TAX_RATE).setScale(2, RoundingMode.HALF_UP);
        BigDecimal total = subtotal.add(deliveryFee).add(tax).setScale(2, RoundingMode.HALF_UP);
        return new PricingBreakdown(subtotal, deliveryFee, tax, total);
    }

    public record PricingBreakdown(
            BigDecimal subtotal,
            BigDecimal deliveryFee,
            BigDecimal tax,
            BigDecimal total) {
    }
}
