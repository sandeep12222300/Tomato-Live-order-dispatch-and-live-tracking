package com.tomatolive.payment.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.payment.domain.model.Payment;

import java.util.Optional;

/**
 * Outbound port: payment persistence.
 */
public interface PaymentRepository {

    Payment save(Payment payment);

    Optional<Payment> findById(EntityId id);

    Optional<Payment> findByOrderIdForUpdate(EntityId orderId);
}
