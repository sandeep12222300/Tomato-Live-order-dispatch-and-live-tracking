package com.tomatolive.payment.application.port;

/**
 * Verifies authenticity and freshness of raw inbound payment webhook payloads.
 * Kept strictly independent of payment/order business processing.
 */
public interface WebhookVerifier {

    void verify(byte[] rawBody, String signatureHeader);
}
