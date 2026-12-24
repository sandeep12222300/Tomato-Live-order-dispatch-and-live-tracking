package com.tomatolive.dispatch.presentation;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/dispatch")
@Tag(name = "Dispatch", description = "Rider assignment and dispatch coordination")
public class DispatchController {

    @GetMapping("/orders/{orderId}")
    @Operation(summary = "Get dispatch assignment for an order")
    public ResponseEntity<Void> getAssignment(@PathVariable String orderId) {
        return ResponseEntity.noContent().build();
    }
}
