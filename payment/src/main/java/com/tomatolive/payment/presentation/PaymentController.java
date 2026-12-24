package com.tomatolive.payment.presentation;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/payments")
@Tag(name = "Payments", description = "Payment processing and transaction records")
public class PaymentController {

    @GetMapping("/{id}")
    @Operation(summary = "Retrieve a payment by ID")
    public ResponseEntity<Void> getPayment(@PathVariable String id) {
        return ResponseEntity.noContent().build();
    }
}
