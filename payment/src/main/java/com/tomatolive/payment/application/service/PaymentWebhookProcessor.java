package com.tomatolive.payment.application.service;

import com.tomatolive.common.domain.exception.DomainRuleViolationException;
import com.tomatolive.common.domain.exception.ResourceNotFoundException;
import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.payment.application.port.OrderPaymentPort;
import com.tomatolive.payment.application.port.OrderPaymentPort.OrderPaymentSnapshot;
import com.tomatolive.payment.application.port.PaymentProvider;
import com.tomatolive.payment.application.port.PaymentRepository;
import com.tomatolive.payment.application.port.ProcessedWebhookRepository;
import com.tomatolive.payment.domain.model.Payment;
import com.tomatolive.payment.domain.model.PaymentMethod;
import com.tomatolive.payment.domain.model.PaymentStatus;
import com.tomatolive.payment.domain.model.ProcessedWebhook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Transactional core processor for verified payment webhook events.
 * Claims deduplication row, validates amount and payment status transitions, and updates
 * order payment-confirmation status without automatically accepting the order.
 */
@Service
public class PaymentWebhookProcessor {

    private static final String EVENT_PAYMENT_SUCCEEDED = "payment.succeeded";
    private static final String EVENT_PAYMENT_FAILED = "payment.failed";
    private static final String EVENT_PAYMENT_REFUNDED = "payment.refunded";

    private final PaymentRepository paymentRepository;
    private final ProcessedWebhookRepository processedWebhookRepository;
    private final OrderPaymentPort orderPaymentPort;
    private final PaymentProvider paymentProvider;

    public PaymentWebhookProcessor(PaymentRepository paymentRepository,
                                   ProcessedWebhookRepository processedWebhookRepository,
                                   OrderPaymentPort orderPaymentPort,
                                   PaymentProvider paymentProvider) {
        this.paymentRepository = paymentRepository;
        this.processedWebhookRepository = processedWebhookRepository;
        this.orderPaymentPort = orderPaymentPort;
        this.paymentProvider = paymentProvider;
    }

    @Transactional
    public WebhookProcessingResult process(WebhookEventPayload event, String payloadHash) {
        String provider = paymentProvider.providerName();
        if (processedWebhookRepository.existsByProviderAndExternalEventId(provider, event.id())) {
            return new WebhookProcessingResult("duplicate", event.id(), event.type(),
                    event.data() == null ? null : event.data().orderId());
        }

        Instant now = Instant.now();
        // Flush immediately so unique-constraint races surface cleanly before mutating business state
        processedWebhookRepository.recordProcessedAndFlush(new ProcessedWebhook(
                EntityId.generate(), provider, event.id(), event.type(), payloadHash, now));

        return switch (event.type()) {
            case EVENT_PAYMENT_SUCCEEDED -> handleSucceeded(event, provider, now);
            case EVENT_PAYMENT_FAILED -> handleFailed(event, provider, now);
            case EVENT_PAYMENT_REFUNDED -> handleRefunded(event, provider, now);
            default -> new WebhookProcessingResult("ignored", event.id(), event.type(),
                    event.data() == null ? null : event.data().orderId());
        };
    }

    private WebhookProcessingResult handleSucceeded(WebhookEventPayload event, String provider, Instant now) {
        EntityId orderId = parseOrderId(event);
        BigDecimal webhookAmount = requirePositiveAmount(event);

        OrderPaymentSnapshot order = orderPaymentPort.lockOrderForPayment(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId.toString()));
        verifyAmountMatches("order total", webhookAmount, order.totalAmount());

        Optional<Payment> existingPayment = paymentRepository.findByOrderIdForUpdate(orderId);
        Payment payment = existingPayment
                .map(p -> transitionPayment(p, webhookAmount, PaymentStatus.CAPTURED, event.id(), now))
                .orElseGet(() -> new Payment(
                        EntityId.generate(),
                        orderId,
                        order.totalAmount(),
                        order.currency(),
                        PaymentStatus.CAPTURED,
                        PaymentMethod.CARD,
                        event.id(),
                        "webhook:" + provider + ":" + event.id(),
                        now,
                        now,
                        now));
        Payment saved = paymentRepository.save(payment);

        // Move order to payment-confirmed workflow; restaurant acceptance remains a separate action
        orderPaymentPort.markOrderPaid(
                orderId, order.orderStatus(), now, event.id(), saved.getId(), saved.getAmount(), provider);
        return new WebhookProcessingResult("processed", event.id(), event.type(), orderId.toString());
    }

    private WebhookProcessingResult handleFailed(WebhookEventPayload event, String provider, Instant now) {
        EntityId orderId = parseOrderId(event);
        BigDecimal webhookAmount = requirePositiveAmount(event);

        OrderPaymentSnapshot order = orderPaymentPort.lockOrderForPayment(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId.toString()));
        verifyAmountMatches("order total", webhookAmount, order.totalAmount());

        Optional<Payment> existingPayment = paymentRepository.findByOrderIdForUpdate(orderId);
        Payment payment = existingPayment
                .map(p -> transitionPayment(p, webhookAmount, PaymentStatus.FAILED, event.id(), now))
                .orElseGet(() -> new Payment(
                        EntityId.generate(),
                        orderId,
                        order.totalAmount(),
                        order.currency(),
                        PaymentStatus.FAILED,
                        PaymentMethod.CARD,
                        event.id(),
                        "webhook:" + provider + ":" + event.id(),
                        now,
                        now,
                        now));
        Payment saved = paymentRepository.save(payment);

        orderPaymentPort.markOrderPaymentFailed(
                orderId, order.orderStatus(), now, event.id(), saved.getId(), saved.getAmount(), provider);
        return new WebhookProcessingResult("processed", event.id(), event.type(), orderId.toString());
    }

    private WebhookProcessingResult handleRefunded(WebhookEventPayload event, String provider, Instant now) {
        EntityId orderId = parseOrderId(event);
        BigDecimal webhookAmount = requirePositiveAmount(event);

        OrderPaymentSnapshot order = orderPaymentPort.lockOrderForPayment(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId.toString()));
        verifyAmountMatches("order total", webhookAmount, order.totalAmount());

        Payment existing = paymentRepository.findByOrderIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Payment for order", orderId.toString()));
        Payment refunded = transitionPayment(existing, webhookAmount, PaymentStatus.REFUNDED, event.id(), now);
        Payment saved = paymentRepository.save(refunded);

        orderPaymentPort.markOrderRefunded(
                orderId, order.orderStatus(), now, event.id(), saved.getId(), saved.getAmount(), provider);
        return new WebhookProcessingResult("processed", event.id(), event.type(), orderId.toString());
    }

    private static Payment transitionPayment(Payment current,
                                             BigDecimal webhookAmount,
                                             PaymentStatus target,
                                             String providerRef,
                                             Instant now) {
        verifyAmountMatches("payment amount", webhookAmount, current.getAmount());
        current.getStatus().requireTransitionTo(target);
        return new Payment(
                current.getId(),
                current.getOrderId(),
                current.getAmount(),
                current.getCurrency(),
                target,
                current.getMethod(),
                current.getProviderReference() != null ? current.getProviderReference() : providerRef,
                current.getIdempotencyKey(),
                current.getInitiatedAt(),
                current.getCreatedAt(),
                now);
    }

    private static EntityId parseOrderId(WebhookEventPayload event) {
        if (event.data() == null || event.data().orderId() == null || event.data().orderId().isBlank()) {
            throw new IllegalArgumentException("Webhook data.order_id is required");
        }
        try {
            return EntityId.of(UUID.fromString(event.data().orderId().trim()));
        } catch (IllegalArgumentException ex) {
            throw new ResourceNotFoundException("Order", event.data().orderId());
        }
    }

    private static BigDecimal requirePositiveAmount(WebhookEventPayload event) {
        if (event.data() == null || event.data().amount() == null
                || event.data().amount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Webhook data.amount must be positive");
        }
        return event.data().amount();
    }

    private static void verifyAmountMatches(String label, BigDecimal actual, BigDecimal expected) {
        if (actual.compareTo(expected) != 0) {
            throw new DomainRuleViolationException(
                    "Payment amount mismatch against " + label + ": expected " + expected + ", got " + actual);
        }
    }
}
