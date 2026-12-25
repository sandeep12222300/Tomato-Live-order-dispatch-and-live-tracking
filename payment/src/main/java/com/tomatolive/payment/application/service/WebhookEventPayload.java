package com.tomatolive.payment.application.service;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * Inbound payment webhook payload matching the provider contract.
 */
public record WebhookEventPayload(
        String id,
        String type,
        WebhookData data) {

    public record WebhookData(
            @JsonProperty("order_id") String orderId,
            BigDecimal amount) {
    }
}
