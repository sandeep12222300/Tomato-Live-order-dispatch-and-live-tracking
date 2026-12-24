package com.tomatolive.rider.presentation;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/riders")
@Tag(name = "Riders", description = "Rider profile and availability")
public class RiderController {

    @GetMapping("/available")
    @Operation(summary = "List all available riders")
    public ResponseEntity<Void> listAvailableRiders() {
        return ResponseEntity.noContent().build();
    }
}
