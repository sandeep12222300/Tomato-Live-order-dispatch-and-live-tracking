package com.tomatolive.payment.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.payment.domain.model.PaymentMethod;
import com.tomatolive.payment.domain.model.PaymentStatus;

import java.math.BigDecimal;

/**
 * Outbound port abstracting external payment gateway integrations.
 */
public interface PaymentProvider {

    String providerName();

    PaymentInitiationResult initiatePayment(PaymentInitiationRequest request);

    PaymentRefundResult refundPayment(String providerReference, BigDecimal amount, String currency);

    record PaymentInitiationRequest(
            EntityId orderId,
            BigDecimal amount,
            String currency,
            PaymentMethod method,
            String idempotencyKey) {
    }

    record PaymentInitiationResult(String providerReference, PaymentStatus status) {
    }

    record PaymentRefundResult(String refundReference, PaymentStatus status) {
    }
}
