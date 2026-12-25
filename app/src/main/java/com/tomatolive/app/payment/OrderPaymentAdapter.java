package com.tomatolive.app.payment;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.common.domain.model.OutboxStatus;
import com.tomatolive.infrastructure.persistence.OutboxEventEntity;
import com.tomatolive.order.domain.model.OrderPaymentStatus;
import com.tomatolive.order.domain.model.OrderStatus;
import com.tomatolive.order.infrastructure.persistence.OrderEntity;
import com.tomatolive.order.infrastructure.persistence.OrderEventEntity;
import com.tomatolive.payment.application.port.OrderPaymentPort;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Adapter updating order payment-confirmation state inside the active payment transaction.
 * Never modifies {@code orders.status} — restaurant acceptance remains a separate action.
 */
@Component
public class OrderPaymentAdapter implements OrderPaymentPort {

    private final EntityManager entityManager;
    private final ObjectMapper objectMapper;

    public OrderPaymentAdapter(EntityManager entityManager, ObjectMapper objectMapper) {
        this.entityManager = entityManager;
        this.objectMapper = objectMapper;
    }

    @Override
    public Optional<OrderPaymentSnapshot> lockOrderForPayment(EntityId orderId) {
        OrderEntity entity = entityManager.find(OrderEntity.class, orderId.value(), LockModeType.PESSIMISTIC_WRITE);
        if (entity == null) {
            return Optional.empty();
        }
        return Optional.of(new OrderPaymentSnapshot(
                EntityId.of(entity.getId()),
                entity.getStatus().name(),
                entity.getPaymentStatus().name(),
                entity.getTotalAmount(),
                entity.getCurrency()));
    }

    @Override
    public void markOrderPaid(EntityId orderId,
                              String currentOrderStatus,
                              Instant paidAt,
                              String eventId,
                              EntityId paymentId,
                              BigDecimal amount,
                              String provider) {
        updateOrderPaymentStatus(orderId.value(), OrderPaymentStatus.PAID, paidAt, paidAt);
        String payload = toJson(new PaymentEventPayload(eventId, paymentId.toString(), amount.toPlainString(),
                provider, "PAID"));
        recordOrderEvent(orderId.value(), currentOrderStatus, "Payment confirmed", payload, paidAt);
        entityManager.persist(new OutboxEventEntity(
                UUID.randomUUID(),
                "Payment",
                paymentId.value(),
                "PAYMENT_SUCCEEDED",
                payload,
                OutboxStatus.PENDING,
                0,
                paidAt,
                null));
    }

    @Override
    public void markOrderPaymentFailed(EntityId orderId,
                                       String currentOrderStatus,
                                       Instant occurredAt,
                                       String eventId,
                                       EntityId paymentId,
                                       BigDecimal amount,
                                       String provider) {
        updateOrderPaymentStatus(orderId.value(), OrderPaymentStatus.FAILED, null, occurredAt);
        String payload = toJson(new PaymentEventPayload(eventId, paymentId.toString(), amount.toPlainString(),
                provider, "FAILED"));
        recordOrderEvent(orderId.value(), currentOrderStatus, "Payment failed", payload, occurredAt);
    }

    @Override
    public void markOrderRefunded(EntityId orderId,
                                  String currentOrderStatus,
                                  Instant occurredAt,
                                  String eventId,
                                  EntityId paymentId,
                                  BigDecimal amount,
                                  String provider) {
        updateOrderPaymentStatus(orderId.value(), OrderPaymentStatus.REFUNDED, null, occurredAt);
        String payload = toJson(new PaymentEventPayload(eventId, paymentId.toString(), amount.toPlainString(),
                provider, "REFUNDED"));
        recordOrderEvent(orderId.value(), currentOrderStatus, "Payment refunded", payload, occurredAt);
    }

    private void updateOrderPaymentStatus(UUID orderId,
                                          OrderPaymentStatus paymentStatus,
                                          Instant paidAt,
                                          Instant updatedAt) {
        entityManager.createQuery("""
                UPDATE OrderEntity o
                SET o.paymentStatus = :paymentStatus, o.paidAt = :paidAt, o.updatedAt = :updatedAt
                WHERE o.id = :id
                """)
                .setParameter("paymentStatus", paymentStatus)
                .setParameter("paidAt", paidAt)
                .setParameter("updatedAt", updatedAt)
                .setParameter("id", orderId)
                .executeUpdate();
    }

    private void recordOrderEvent(UUID orderId,
                                  String currentOrderStatus,
                                  String reason,
                                  String payload,
                                  Instant occurredAt) {
        OrderEntity orderRef = entityManager.getReference(OrderEntity.class, orderId);
        OrderStatus status = OrderStatus.valueOf(currentOrderStatus);
        entityManager.persist(new OrderEventEntity(
                UUID.randomUUID(),
                orderRef,
                status,
                status,
                null,
                reason,
                payload,
                Timestamp.from(occurredAt).toInstant()));
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize payment event payload", ex);
        }
    }

    private record PaymentEventPayload(
            String eventId,
            String paymentId,
            String amount,
            String provider,
            String paymentStatus) {
    }
}
