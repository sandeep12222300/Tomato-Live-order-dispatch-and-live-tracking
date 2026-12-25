package com.tomatolive.tracking.application.service;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.tracking.application.port.RiderAvailabilityService;
import com.tomatolive.tracking.application.port.RiderLocationRepository;
import com.tomatolive.tracking.application.port.RiderStatusPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Coordinates rider online/offline transitions based on location heartbeats and silence duration.
 * Only touches PostgreSQL when a rider transitions online or becomes silent — never per GPS ping.
 */
@Service
public class DefaultRiderAvailabilityService implements RiderAvailabilityService {

    private static final Logger LOG = LoggerFactory.getLogger(DefaultRiderAvailabilityService.class);

    private final RiderLocationRepository locationRepository;
    private final RiderStatusPort riderStatusPort;
    private final Duration silentThreshold;

    @Autowired
    public DefaultRiderAvailabilityService(
            RiderLocationRepository locationRepository,
            RiderStatusPort riderStatusPort,
            @Value("${tomatolive.tracking.silent-threshold-seconds:60}") long silentThresholdSeconds) {
        this(locationRepository, riderStatusPort, Duration.ofSeconds(silentThresholdSeconds));
    }

    public DefaultRiderAvailabilityService(RiderLocationRepository locationRepository,
                                           RiderStatusPort riderStatusPort,
                                           Duration silentThreshold) {
        if (silentThreshold == null || silentThreshold.isNegative() || silentThreshold.isZero()) {
            throw new IllegalArgumentException("silentThreshold must be positive");
        }
        this.locationRepository = locationRepository;
        this.riderStatusPort = riderStatusPort;
        this.silentThreshold = silentThreshold;
    }

    @Override
    public void markRiderOnline(EntityId riderId, Instant seenAt) {
        riderStatusPort.markOnlineIfOffline(riderId, seenAt);
    }

    @Override
    public int markSilentRidersOffline(Instant now) {
        Instant cutoff = now.minus(silentThreshold);
        List<EntityId> silentRiders = locationRepository.evictSilentRiders(cutoff);
        if (silentRiders.isEmpty()) {
            return 0;
        }
        int updated = riderStatusPort.markOffline(silentRiders, now);
        LOG.info("Evicted {} silent riders from Redis GEO and marked {} offline", silentRiders.size(), updated);
        return updated;
    }
}
