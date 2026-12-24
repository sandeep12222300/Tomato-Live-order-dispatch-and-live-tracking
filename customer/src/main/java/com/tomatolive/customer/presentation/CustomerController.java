package com.tomatolive.customer.presentation;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Customer REST endpoints — use-case implementations will be wired in subsequent iterations.
 */
@RestController
@RequestMapping("/api/v1/customers")
@Tag(name = "Customers", description = "Customer profile management")
public class CustomerController {

    @GetMapping("/{id}")
    @Operation(summary = "Retrieve a customer profile by ID")
    public ResponseEntity<Void> getCustomer(@PathVariable String id) {
        // Use-case delegation will be added when the application service is implemented.
        return ResponseEntity.noContent().build();
    }
}
