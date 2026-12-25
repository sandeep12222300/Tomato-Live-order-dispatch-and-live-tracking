package com.tomatolive.tracking.infrastructure.redis;

import com.tomatolive.tracking.application.port.RiderAvailabilityService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Periodically evicts riders silent for 60+ seconds from Redis GEO and marks them OFFLINE.
 */
@Component
public class SilentRiderSweepScheduler {

    private final RiderAvailabilityService availabilityService;

    public SilentRiderSweepScheduler(RiderAvailabilityService availabilityService) {
        this.availabilityService = availabilityService;
    }

    @Scheduled(fixedDelayString = "${tomatolive.tracking.sweep-interval-ms:15000}")
    public void sweep() {
        availabilityService.markSilentRidersOffline(Instant.now());
    }
}
