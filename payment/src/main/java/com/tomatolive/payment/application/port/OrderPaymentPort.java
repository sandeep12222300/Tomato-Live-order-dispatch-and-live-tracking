package com.tomatolive.payment.application.port;

import com.tomatolive.common.domain.model.EntityId;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;

/**
 * Outbound port: updates order payment-confirmation status without altering restaurant acceptance.
 */
public interface OrderPaymentPort {

    Optional<OrderPaymentSnapshot> lockOrderForPayment(EntityId orderId);

    void markOrderPaid(EntityId orderId,
                       String currentOrderStatus,
                       Instant paidAt,
                       String eventId,
                       EntityId paymentId,
                       BigDecimal amount,
                       String provider);

    void markOrderPaymentFailed(EntityId orderId,
                                String currentOrderStatus,
                                Instant occurredAt,
                                String eventId,
                                EntityId paymentId,
                                BigDecimal amount,
                                String provider);

    void markOrderRefunded(EntityId orderId,
                           String currentOrderStatus,
                           Instant occurredAt,
                           String eventId,
                           EntityId paymentId,
                           BigDecimal amount,
                           String provider);

    record OrderPaymentSnapshot(
            EntityId orderId,
            String orderStatus,
            String paymentStatus,
            BigDecimal totalAmount,
            String currency) {
    }
}
