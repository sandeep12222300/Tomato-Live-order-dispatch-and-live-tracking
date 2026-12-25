package com.tomatolive.payment.application.service;

/**
 * Outcome returned from webhook processing.
 */
public record WebhookProcessingResult(
        String status,
        String eventId,
        String eventType,
        String orderId) {
}
