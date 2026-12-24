package com.tomatolive.app.order;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.common.domain.model.OutboxStatus;
import com.tomatolive.infrastructure.persistence.OutboxEventEntity;
import com.tomatolive.order.application.port.OrderOutboxPort;
import com.tomatolive.order.domain.model.Order;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA-backed transactional outbox writer reusing {@link OutboxEventEntity}.
 * Writes inside the active order transaction so state change and outbox row commit atomically.
 */
@Component
public class OrderOutboxJpaAdapter implements OrderOutboxPort {

    private final EntityManager entityManager;
    private final ObjectMapper objectMapper;

    public OrderOutboxJpaAdapter(EntityManager entityManager, ObjectMapper objectMapper) {
        this.entityManager = entityManager;
        this.objectMapper = objectMapper;
    }

    @Override
    public void publishOrderReady(Order order, Instant occurredAt) {
        String payload = toJson(new OrderReadyPayload(
                order.getId().toString(),
                order.getCustomerId().toString(),
                order.getRestaurantId().toString(),
                order.getStatus().name(),
                occurredAt.toString()));

        OutboxEventEntity outbox = new OutboxEventEntity(
                UUID.randomUUID(),
                "Order",
                order.getId().value(),
                "ORDER_READY",
                payload,
                OutboxStatus.PENDING,
                0,
                occurredAt,
                null);
        entityManager.persist(outbox);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize ORDER_READY outbox payload", ex);
        }
    }

    private record OrderReadyPayload(
            String orderId,
            String customerId,
            String restaurantId,
            String status,
            String occurredAt) {
    }
}
