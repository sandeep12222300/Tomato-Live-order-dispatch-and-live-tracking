package com.tomatolive.tracking.presentation;

import com.tomatolive.common.domain.exception.ResourceNotFoundException;
import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.tracking.application.port.NearbyRiderFinder;
import com.tomatolive.tracking.application.port.NearbyRiderFinder.NearbyRider;
import com.tomatolive.tracking.application.port.RiderLocationRepository;
import com.tomatolive.tracking.domain.model.RiderLocation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-only tracking and nearby-rider discovery endpoints backed by Redis GEO.
 */
@RestController
@RequestMapping("/api/v1/tracking")
@Tag(name = "Tracking", description = "Real-time order and rider location tracking")
public class TrackingController {

    private static final double MAX_RADIUS_KM = 50.0;
    private static final int MAX_LIMIT = 100;

    private final RiderLocationRepository locationRepository;
    private final NearbyRiderFinder nearbyRiderFinder;
    private final Optional<RiderLocationAccessGuard> accessGuard;

    public TrackingController(RiderLocationRepository locationRepository,
                              NearbyRiderFinder nearbyRiderFinder,
                              Optional<RiderLocationAccessGuard> accessGuard) {
        this.locationRepository = locationRepository;
        this.nearbyRiderFinder = nearbyRiderFinder;
        this.accessGuard = accessGuard;
    }

    @GetMapping("/riders/{riderId}/location")
    @Operation(summary = "Get the last known location of a rider")
    public ResponseEntity<RiderLocationResponse> getRiderLocation(@PathVariable UUID riderId) {
        accessGuard.ifPresent(guard -> guard.verifyCanReadRiderLocation(EntityId.of(riderId)));
        RiderLocation location = locationRepository.findByRiderId(EntityId.of(riderId))
                .orElseThrow(() -> new ResourceNotFoundException("Rider location", riderId.toString()));
        return ResponseEntity.ok(new RiderLocationResponse(
                location.riderId().toString(),
                location.latitude(),
                location.longitude(),
                location.recordedAt()));
    }

    @GetMapping("/riders/nearby")
    @Operation(summary = "Find active riders within the given radius in kilometers (ADMIN)")
    public ResponseEntity<List<NearbyRiderResponse>> findNearbyRiders(
            @RequestParam double latitude,
            @RequestParam double longitude,
            @RequestParam(defaultValue = "5.0") double radiusKm,
            @RequestParam(defaultValue = "20") int limit) {
        if (!Double.isFinite(radiusKm) || radiusKm <= 0.0 || radiusKm > MAX_RADIUS_KM) {
            throw new IllegalArgumentException("radiusKm must be between 0 and " + MAX_RADIUS_KM);
        }
        if (limit < 1 || limit > MAX_LIMIT) {
            throw new IllegalArgumentException("limit must be between 1 and " + MAX_LIMIT);
        }
        List<NearbyRider> riders = nearbyRiderFinder.findNearby(latitude, longitude, radiusKm, limit);
        List<NearbyRiderResponse> response = riders.stream()
                .map(r -> new NearbyRiderResponse(
                        r.riderId().toString(), r.latitude(), r.longitude(), r.distanceKm(), r.lastSeen()))
                .toList();
        return ResponseEntity.ok(response);
    }

    public record RiderLocationResponse(
            String riderId,
            double latitude,
            double longitude,
            Instant recordedAt) {
    }

    public record NearbyRiderResponse(
            String riderId,
            double latitude,
            double longitude,
            double distanceKm,
            Instant lastSeen) {
    }
}
