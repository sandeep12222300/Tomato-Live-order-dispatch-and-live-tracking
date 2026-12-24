package com.tomatolive.tracking.presentation;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tracking")
@Tag(name = "Tracking", description = "Real-time order and rider location tracking")
public class TrackingController {

    @GetMapping("/riders/{riderId}/location")
    @Operation(summary = "Get the last known location of a rider")
    public ResponseEntity<Void> getRiderLocation(@PathVariable String riderId) {
        return ResponseEntity.noContent().build();
    }
}
