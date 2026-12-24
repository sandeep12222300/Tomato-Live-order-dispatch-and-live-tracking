package com.tomatolive.common;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.common.domain.model.IdempotencyKey;
import com.tomatolive.common.domain.model.OutboxEvent;
import com.tomatolive.common.domain.model.OutboxStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdempotencyAndOutboxTest {

    private static final Instant NOW = Instant.parse("2026-12-24T07:00:00Z");

    @Test
    void idempotencyKeyRequiresExpiryAfterCreation() {
        assertThatThrownBy(() -> new IdempotencyKey(
                EntityId.generate(), "orders.create", "key-1", "hash", 201, "{}", NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void idempotencyKeyRejectsInvalidHttpStatus() {
        assertThatThrownBy(() -> new IdempotencyKey(
                EntityId.generate(), "orders.create", "key-1", "hash", 99, "{}", NOW, NOW.plusSeconds(60)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void outboxPublishedRequiresPublishedAt() {
        assertThatThrownBy(() -> new OutboxEvent(
                EntityId.generate(), "Order", EntityId.generate(), "OrderCreated",
                "{}", OutboxStatus.PUBLISHED, 0, NOW, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void outboxPendingForbidsPublishedAt() {
        assertThatThrownBy(() -> new OutboxEvent(
                EntityId.generate(), "Order", EntityId.generate(), "OrderCreated",
                "{}", OutboxStatus.PENDING, 0, NOW, NOW.plusSeconds(5)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void outboxRejectsNegativeRetryCount() {
        assertThatThrownBy(() -> new OutboxEvent(
                EntityId.generate(), "Order", EntityId.generate(), "OrderCreated",
                "{}", OutboxStatus.PENDING, -1, NOW, null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validPublishedOutboxEventIsAccepted() {
        OutboxEvent event = new OutboxEvent(
                EntityId.generate(), "Order", EntityId.generate(), "OrderCreated",
                "{\"id\":\"1\"}", OutboxStatus.PUBLISHED, 1, NOW, NOW.plusSeconds(2));
        assertThat(event.status()).isEqualTo(OutboxStatus.PUBLISHED);
    }
}
