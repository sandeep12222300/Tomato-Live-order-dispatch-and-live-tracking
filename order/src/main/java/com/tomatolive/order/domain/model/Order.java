package com.tomatolive.order.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Order aggregate root.
 * Stores monetary amounts using BigDecimal and UTC timestamps; never stores GPS history.
 */
public final class Order {

    private static final Pattern ISO_CURRENCY = Pattern.compile("^[A-Z]{3}$");

    private final EntityId id;
    private final EntityId customerId;
    private final EntityId restaurantId;
    private final OrderStatus status;
    private final String deliveryAddress;
    private final String currency;
    private final List<OrderItem> items;
    private final BigDecimal subtotalAmount;
    private final BigDecimal deliveryFee;
    private final BigDecimal taxAmount;
    private final BigDecimal totalAmount;
    private final Instant placedAt;
    private final Instant createdAt;
    private final Instant updatedAt;

    public Order(EntityId id,
                 EntityId customerId,
                 EntityId restaurantId,
                 OrderStatus status,
                 String deliveryAddress,
                 String currency,
                 List<OrderItem> items,
                 BigDecimal subtotalAmount,
                 BigDecimal deliveryFee,
                 BigDecimal taxAmount,
                 BigDecimal totalAmount,
                 Instant placedAt,
                 Instant createdAt,
                 Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.customerId = Objects.requireNonNull(customerId, "customerId must not be null");
        this.restaurantId = Objects.requireNonNull(restaurantId, "restaurantId must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        if (deliveryAddress == null || deliveryAddress.isBlank()) {
            throw new IllegalArgumentException("deliveryAddress must not be blank");
        }
        if (currency == null || !ISO_CURRENCY.matcher(currency).matches()) {
            throw new IllegalArgumentException("currency must be an uppercase 3-letter ISO 4217 code");
        }
        Objects.requireNonNull(items, "items must not be null");
        if (items.isEmpty()) {
            throw new IllegalArgumentException("order must contain at least one item");
        }
        validateNonNegative(subtotalAmount, "subtotalAmount");
        validateNonNegative(deliveryFee, "deliveryFee");
        validateNonNegative(taxAmount, "taxAmount");
        validateNonNegative(totalAmount, "totalAmount");
        BigDecimal itemsSubtotal = items.stream()
                .map(OrderItem::lineTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (subtotalAmount.compareTo(itemsSubtotal) != 0) {
            throw new IllegalArgumentException("subtotalAmount must equal the sum of item line totals");
        }
        BigDecimal expectedTotal = subtotalAmount.add(deliveryFee).add(taxAmount);
        if (totalAmount.compareTo(expectedTotal) != 0) {
            throw new IllegalArgumentException("totalAmount must equal subtotalAmount + deliveryFee + taxAmount");
        }
        this.deliveryAddress = deliveryAddress.trim();
        this.currency = currency;
        this.items = List.copyOf(items);
        this.subtotalAmount = subtotalAmount;
        this.deliveryFee = deliveryFee;
        this.taxAmount = taxAmount;
        this.totalAmount = totalAmount;
        this.placedAt = Objects.requireNonNull(placedAt, "placedAt must not be null");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    }

    private static void validateNonNegative(BigDecimal amount, String fieldName) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) < 0) {
            throw new IllegalArgumentException(fieldName + " must be non-negative");
        }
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

    public OrderStatus getStatus() {
        return status;
    }

    public String getDeliveryAddress() {
        return deliveryAddress;
    }

    public String getCurrency() {
        return currency;
    }

    public List<OrderItem> getItems() {
        return items;
    }

    public BigDecimal getSubtotalAmount() {
        return subtotalAmount;
    }

    public BigDecimal getDeliveryFee() {
        return deliveryFee;
    }

    public BigDecimal getTaxAmount() {
        return taxAmount;
    }

    public BigDecimal getTotalAmount() {
        return totalAmount;
    }

    public Instant getPlacedAt() {
        return placedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
