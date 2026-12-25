package com.tomatolive.payment.presentation;

import com.tomatolive.payment.application.service.PaymentWebhookService;
import com.tomatolive.payment.application.service.WebhookProcessingResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Payment REST endpoints including the HMAC-verified raw-body webhook receiver.
 */
@RestController
@Tag(name = "Payments", description = "Payment processing and webhook handling")
public class PaymentController {

    private static final String HEADER_SIGNATURE = "X-Signature";

    private final PaymentWebhookService webhookService;

    public PaymentController(PaymentWebhookService webhookService) {
        this.webhookService = webhookService;
    }

    @PostMapping("/api/payments/webhook")
    @Operation(summary = "Receive and verify signed payment provider webhooks")
    public ResponseEntity<WebhookProcessingResult> handleWebhook(
            @RequestBody byte[] rawBody,
            @RequestHeader(value = HEADER_SIGNATURE, required = false) String signatureHeader) {
        WebhookProcessingResult result = webhookService.handleWebhook(rawBody, signatureHeader);
        return ResponseEntity.ok(result);
    }

    @GetMapping("/api/v1/payments/{id}")
    @Operation(summary = "Retrieve a payment by ID")
    public ResponseEntity<Void> getPayment(@PathVariable String id) {
        return ResponseEntity.noContent().build();
    }
}
