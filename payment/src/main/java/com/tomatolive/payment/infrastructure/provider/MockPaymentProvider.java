package com.tomatolive.payment.infrastructure.provider;

import com.tomatolive.payment.application.port.PaymentProvider;
import com.tomatolive.payment.domain.model.PaymentStatus;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Mock {@link PaymentProvider} adapter for local development and automated testing.
 */
@Component
public class MockPaymentProvider implements PaymentProvider {

    public static final String PROVIDER_NAME = "mock";

    @Override
    public String providerName() {
        return PROVIDER_NAME;
    }

    @Override
    public PaymentInitiationResult initiatePayment(PaymentInitiationRequest request) {
        String reference = "mock_pay_" + UUID.randomUUID();
        return new PaymentInitiationResult(reference, PaymentStatus.PENDING);
    }

    @Override
    public PaymentRefundResult refundPayment(String providerReference, BigDecimal amount, String currency) {
        String refundRef = "mock_ref_" + UUID.randomUUID();
        return new PaymentRefundResult(refundRef, PaymentStatus.REFUNDED);
    }
}
