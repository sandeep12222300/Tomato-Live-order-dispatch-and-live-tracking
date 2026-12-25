package com.tomatolive.tracking.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.tracking.domain.model.RiderLocation;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Outbound port for low-latency rider location storage and silent-rider detection.
 */
public interface RiderLocationRepository {

    UpdateOutcome upsertIfNewer(RiderLocation location);

    Optional<RiderLocation> findByRiderId(EntityId riderId);

    Optional<Instant> findLastSeen(EntityId riderId);

    List<EntityId> evictSilentRiders(Instant cutoff);

    enum UpdateOutcome {
        STALE_IGNORED,
        UPDATED,
        NEWLY_ONLINE
    }
}
