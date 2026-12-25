package com.tomatolive.payment.application.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.payment.application.port.WebhookVerifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Coordinates raw-body signature verification, payload parsing, and concurrent-safe
 * transactional webhook processing.
 * Signature verification always executes before JSON parsing or database access.
 */
@Service
public class PaymentWebhookService {

    private final WebhookVerifier webhookVerifier;
    private final PaymentWebhookProcessor processor;
    private final ObjectMapper objectMapper;

    public PaymentWebhookService(WebhookVerifier webhookVerifier,
                                 PaymentWebhookProcessor processor,
                                 ObjectMapper objectMapper) {
        this.webhookVerifier = webhookVerifier;
        this.processor = processor;
        this.objectMapper = objectMapper;
    }

    public WebhookProcessingResult handleWebhook(byte[] rawBody, String signatureHeader) {
        // 1. Verify raw body HMAC-SHA256 + timestamp tolerance BEFORE touching JSON or DB
        webhookVerifier.verify(rawBody, signatureHeader);

        // 2. Parse and validate envelope fields
        WebhookEventPayload event = parsePayload(rawBody);
        String payloadHash = sha256(rawBody);

        // 3. Process transactionally; handle unique-constraint races cleanly outside the transaction
        try {
            return processor.process(event, payloadHash);
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateConstraintViolation(ex)) {
                return new WebhookProcessingResult(
                        "duplicate",
                        event.id(),
                        event.type(),
                        event.data() == null ? null : event.data().orderId());
            }
            throw ex;
        }
    }

    private static boolean isDuplicateConstraintViolation(DataIntegrityViolationException ex) {
        String message = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : ex.getMessage();
        return message != null
                && (message.toLowerCase().contains("uq_processed_webhooks_provider_event")
                || message.toLowerCase().contains("processed_webhooks"));
    }

    private WebhookEventPayload parsePayload(byte[] rawBody) {
        try {
            WebhookEventPayload event = objectMapper.readValue(rawBody, WebhookEventPayload.class);
            if (event == null || event.id() == null || event.id().isBlank()) {
                throw new IllegalArgumentException("Webhook id is required");
            }
            if (event.type() == null || event.type().isBlank()) {
                throw new IllegalArgumentException("Webhook type is required");
            }
            return event;
        } catch (IOException ex) {
            throw new IllegalArgumentException("Malformed webhook JSON payload");
        }
    }

    private static String sha256(byte[] rawBody) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(rawBody));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm not available", ex);
        }
    }
}
