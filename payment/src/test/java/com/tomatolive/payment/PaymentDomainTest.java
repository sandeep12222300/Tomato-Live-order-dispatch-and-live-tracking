package com.tomatolive.payment;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.payment.domain.model.Payment;
import com.tomatolive.payment.domain.model.PaymentMethod;
import com.tomatolive.payment.domain.model.PaymentStatus;
import com.tomatolive.payment.domain.model.ProcessedWebhook;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentDomainTest {

    private static final Instant NOW = Instant.parse("2026-12-24T07:00:00Z");

    @Test
    void paymentRejectsNonPositiveAmount() {
        assertThatThrownBy(() -> new Payment(
                EntityId.generate(), EntityId.generate(), BigDecimal.ZERO, "INR",
                PaymentStatus.PENDING, PaymentMethod.CARD, null, "idem-1", NOW, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void paymentRejectsBlankIdempotencyKey() {
        assertThatThrownBy(() -> new Payment(
                EntityId.generate(), EntityId.generate(), new BigDecimal("100.00"), "INR",
                PaymentStatus.PENDING, PaymentMethod.CARD, null, " ", NOW, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void processedWebhookRejectsBlankEventId() {
        assertThatThrownBy(() -> new ProcessedWebhook(
                EntityId.generate(), "stripe", " ", "payment.captured", "sha256", NOW))
                .isInstanceOf(IllegalArgumentException.class);

        ProcessedWebhook valid = new ProcessedWebhook(
                EntityId.generate(), "stripe", "evt_123", "payment.captured", "sha256", NOW);
        assertThat(valid.externalEventId()).isEqualTo("evt_123");
    }

    @Test
    void paymentStatusTransitionsEnforceLifecycle() {
        assertThat(PaymentStatus.PENDING.canTransitionTo(PaymentStatus.CAPTURED)).isTrue();
        assertThat(PaymentStatus.PENDING.canTransitionTo(PaymentStatus.FAILED)).isTrue();
        assertThat(PaymentStatus.CAPTURED.canTransitionTo(PaymentStatus.REFUNDED)).isTrue();
        assertThat(PaymentStatus.FAILED.canTransitionTo(PaymentStatus.CAPTURED)).isFalse();
        assertThat(PaymentStatus.REFUNDED.isTerminal()).isTrue();
    }
}
