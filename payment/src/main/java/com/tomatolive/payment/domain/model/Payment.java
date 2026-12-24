package com.tomatolive.payment.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Payment aggregate root with positive BigDecimal amount and idempotency key.
 */
public final class Payment {

    private static final Pattern ISO_CURRENCY = Pattern.compile("^[A-Z]{3}$");

    private final EntityId id;
    private final EntityId orderId;
    private final BigDecimal amount;
    private final String currency;
    private final PaymentStatus status;
    private final PaymentMethod method;
    private final String providerReference;
    private final String idempotencyKey;
    private final Instant initiatedAt;
    private final Instant createdAt;
    private final Instant updatedAt;

    public Payment(EntityId id,
                   EntityId orderId,
                   BigDecimal amount,
                   String currency,
                   PaymentStatus status,
                   PaymentMethod method,
                   String providerReference,
                   String idempotencyKey,
                   Instant initiatedAt,
                   Instant createdAt,
                   Instant updatedAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.orderId = Objects.requireNonNull(orderId, "orderId must not be null");
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        if (currency == null || !ISO_CURRENCY.matcher(currency).matches()) {
            throw new IllegalArgumentException("currency must be an uppercase 3-letter ISO 4217 code");
        }
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new IllegalArgumentException("idempotencyKey must not be blank");
        }
        this.amount = amount;
        this.currency = currency;
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.method = Objects.requireNonNull(method, "method must not be null");
        this.providerReference = providerReference;
        this.idempotencyKey = idempotencyKey.trim();
        this.initiatedAt = Objects.requireNonNull(initiatedAt, "initiatedAt must not be null");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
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

    public String getCurrency() {
        return currency;
    }

    public PaymentStatus getStatus() {
        return status;
    }

    public PaymentMethod getMethod() {
        return method;
    }

    public String getProviderReference() {
        return providerReference;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public Instant getInitiatedAt() {
        return initiatedAt;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }
}
