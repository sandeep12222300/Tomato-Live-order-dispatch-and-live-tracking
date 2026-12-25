package com.tomatolive.tracking.application.service;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.tracking.application.port.RiderAvailabilityService;
import com.tomatolive.tracking.application.port.RiderIdentityPort;
import com.tomatolive.tracking.application.port.RiderLocationRepository;
import com.tomatolive.tracking.application.port.RiderLocationRepository.UpdateOutcome;
import com.tomatolive.tracking.domain.model.RiderLocation;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * Ingests high-frequency (e.g. every 5 seconds) rider GPS pings into Redis GEO.
 * Rejects invalid coordinates, prevents future-clock poisoning, verifies JWT ownership,
 * and avoids per-ping PostgreSQL writes.
 */
@Service
public class LocationIngestionService {

    private static final Duration MAX_FUTURE_SKEW = Duration.ofSeconds(30);

    private final RiderIdentityPort riderIdentityPort;
    private final RiderLocationRepository locationRepository;
    private final RiderAvailabilityService availabilityService;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public LocationIngestionService(RiderIdentityPort riderIdentityPort,
                                    RiderLocationRepository locationRepository,
                                    RiderAvailabilityService availabilityService) {
        this(riderIdentityPort, locationRepository, availabilityService, Clock.systemUTC());
    }

    public LocationIngestionService(RiderIdentityPort riderIdentityPort,
                                    RiderLocationRepository locationRepository,
                                    RiderAvailabilityService availabilityService,
                                    Clock clock) {
        this.riderIdentityPort = riderIdentityPort;
        this.locationRepository = locationRepository;
        this.availabilityService = availabilityService;
        this.clock = clock;
    }

    public IngestionResult ingest(EntityId riderId, double latitude, double longitude, Instant clientTimestamp) {
        riderIdentityPort.verifyCallerOwnsRider(riderId);

        Instant now = clock.instant();
        Instant recordedAt = clientTimestamp == null ? now : clientTimestamp;
        if (recordedAt.isAfter(now.plus(MAX_FUTURE_SKEW))) {
            throw new IllegalArgumentException("Location timestamp cannot be more than 30 seconds in the future");
        }

        RiderLocation location = new RiderLocation(riderId, latitude, longitude, recordedAt);
        UpdateOutcome outcome = locationRepository.upsertIfNewer(location);

        if (outcome == UpdateOutcome.NEWLY_ONLINE) {
            availabilityService.markRiderOnline(riderId, recordedAt);
        }

        String status = outcome == UpdateOutcome.STALE_IGNORED ? "stale_ignored" : "accepted";
        return new IngestionResult(riderId.toString(), latitude, longitude, recordedAt, status);
    }

    public record IngestionResult(
            String riderId,
            double latitude,
            double longitude,
            Instant recordedAt,
            String status) {
    }
}
