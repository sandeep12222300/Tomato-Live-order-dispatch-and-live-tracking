package com.tomatolive.tracking.presentation;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.tracking.application.port.LocationUpdateBroadcastPort;
import com.tomatolive.tracking.application.service.LocationIngestionService;
import com.tomatolive.tracking.application.service.LocationIngestionService.IngestionResult;
import com.tomatolive.tracking.domain.model.RiderLocation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * High-frequency rider GPS ingestion endpoint backed by Redis GEO.
 */
@RestController
@Tag(name = "Tracking", description = "Real-time order and rider location tracking")
public class RiderLocationController {

    private final LocationIngestionService ingestionService;
    private final Optional<LocationUpdateBroadcastPort> broadcastPort;

    public RiderLocationController(LocationIngestionService ingestionService,
                                   Optional<LocationUpdateBroadcastPort> broadcastPort) {
        this.ingestionService = ingestionService;
        this.broadcastPort = broadcastPort;
    }

    @PostMapping("/api/riders/{id}/location")
    @Operation(summary = "Submit a rider GPS location update (validated against JWT rider identity)")
    public ResponseEntity<IngestionResult> updateLocation(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateLocationRequest request) {
        EntityId riderId = EntityId.of(id);
        IngestionResult result = ingestionService.ingest(
                riderId,
                request.latitude(),
                request.longitude(),
                request.timestamp());
        if ("accepted".equals(result.status())) {
            broadcastPort.ifPresent(port -> port.broadcastLocationUpdate(
                    new RiderLocation(riderId, result.latitude(), result.longitude(), result.recordedAt())));
        }
        return ResponseEntity.ok(result);
    }

    public record UpdateLocationRequest(
            @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
            @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,
            Instant timestamp) {
    }
}
