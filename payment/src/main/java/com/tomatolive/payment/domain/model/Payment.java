package com.tomatolive.payment.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Payment aggregate root.
 */
public final class Payment {

    private final EntityId id;
    private final EntityId orderId;
    private final BigDecimal amount;
    private final PaymentStatus status;
    private final PaymentMethod method;
    private final Instant initiatedAt;

    public Payment(EntityId id,
                   EntityId orderId,
                   BigDecimal amount,
                   PaymentStatus status,
                   PaymentMethod method,
                   Instant initiatedAt) {
        this.id = id;
        this.orderId = orderId;
        this.amount = amount;
        this.status = status;
        this.method = method;
        this.initiatedAt = initiatedAt;
    }

    public EntityId getId() {
        return id;
    }

    public EntityId getOrderId() {
        return orderId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public PaymentMethod getMethod() {
        return method;
    }

    public Instant getInitiatedAt() {
        return initiatedAt;
    }
}
