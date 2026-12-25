package com.tomatolive.tracking.application.port;

import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;

/**
 * Manages rider online/offline availability transitions triggered by location heartbeats and silence sweeps.
 */
public interface RiderAvailabilityService {

    void markRiderOnline(EntityId riderId, Instant seenAt);

    int markSilentRidersOffline(Instant now);
}
