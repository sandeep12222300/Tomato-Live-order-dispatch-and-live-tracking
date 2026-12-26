package com.tomatolive.order.infrastructure.persistence;

import com.tomatolive.order.domain.model.OrderPaymentStatus;
import com.tomatolive.order.domain.model.OrderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * JPA mapping for the {@code orders} table.
 * No bidirectional collections or cascade deletes; no GPS history stored here.
 */
@Entity
@Table(name = "orders")
public class OrderEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "customer_id", nullable = false)
    private UUID customerId;

    @Column(name = "restaurant_id", nullable = false)
    private UUID restaurantId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    private OrderStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_status", nullable = false, length = 32)
    private OrderPaymentStatus paymentStatus;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "delivery_address", nullable = false, length = 500)
    private String deliveryAddress;

    @Column(name = "delivery_latitude")
    private Double deliveryLatitude;

    @Column(name = "delivery_longitude")
    private Double deliveryLongitude;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "subtotal_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal subtotalAmount;

    @Column(name = "delivery_fee", nullable = false, precision = 12, scale = 2)
    private BigDecimal deliveryFee;

    @Column(name = "tax_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal taxAmount;

    @Column(name = "total_amount", nullable = false, precision = 12, scale = 2)
    private BigDecimal totalAmount;

    @Column(name = "placed_at", nullable = false)
    private Instant placedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected OrderEntity() {
    }

    public OrderEntity(UUID id,
                       UUID customerId,
                       UUID restaurantId,
                       OrderStatus status,
                       String deliveryAddress,
                       String currency,
                       BigDecimal subtotalAmount,
                       BigDecimal deliveryFee,
                       BigDecimal taxAmount,
                       BigDecimal totalAmount,
                       Instant placedAt,
                       Instant createdAt,
                       Instant updatedAt) {
        this(id, customerId, restaurantId, status, OrderPaymentStatus.AWAITING_PAYMENT, null,
                deliveryAddress, currency, subtotalAmount, deliveryFee, taxAmount, totalAmount,
                placedAt, createdAt, updatedAt);
    }

    public OrderEntity(UUID id,
                       UUID customerId,
                       UUID restaurantId,
                       OrderStatus status,
                       OrderPaymentStatus paymentStatus,
                       Instant paidAt,
                       String deliveryAddress,
                       String currency,
                       BigDecimal subtotalAmount,
                       BigDecimal deliveryFee,
                       BigDecimal taxAmount,
                       BigDecimal totalAmount,
                       Instant placedAt,
                       Instant createdAt,
                       Instant updatedAt) {
        this(id, customerId, restaurantId, status, paymentStatus, paidAt,
                deliveryAddress, null, null, currency, subtotalAmount, deliveryFee, taxAmount, totalAmount,
                placedAt, createdAt, updatedAt);
    }

    public OrderEntity(UUID id,
                       UUID customerId,
                       UUID restaurantId,
                       OrderStatus status,
                       OrderPaymentStatus paymentStatus,
                       Instant paidAt,
                       String deliveryAddress,
                       Double deliveryLatitude,
                       Double deliveryLongitude,
                       String currency,
                       BigDecimal subtotalAmount,
                       BigDecimal deliveryFee,
                       BigDecimal taxAmount,
                       BigDecimal totalAmount,
                       Instant placedAt,
                       Instant createdAt,
                       Instant updatedAt) {
        this.id = id;
        this.customerId = customerId;
        this.restaurantId = restaurantId;
        this.status = status;
        this.paymentStatus = paymentStatus;
        this.paidAt = paidAt;
        this.deliveryAddress = deliveryAddress;
        this.deliveryLatitude = deliveryLatitude;
        this.deliveryLongitude = deliveryLongitude;
        this.currency = currency;
        this.subtotalAmount = subtotalAmount;
        this.deliveryFee = deliveryFee;
        this.taxAmount = taxAmount;
        this.totalAmount = totalAmount;
        this.placedAt = placedAt;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getCustomerId() {
        return customerId;
    }

    public UUID getRestaurantId() {
        return restaurantId;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public OrderPaymentStatus getPaymentStatus() {
        return paymentStatus;
    }

    public Instant getPaidAt() {
        return paidAt;
    }

    public String getDeliveryAddress() {
        return deliveryAddress;
    }

    public Double getDeliveryLatitude() {
        return deliveryLatitude;
    }

    public Double getDeliveryLongitude() {
        return deliveryLongitude;
    }

    public String getCurrency() {
        return currency;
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
