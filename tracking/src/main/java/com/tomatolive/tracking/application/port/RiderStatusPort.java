package com.tomatolive.tracking.application.port;

import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;
import java.util.List;

/**
 * Targeted persistence port for updating rider status without full entity loads.
 */
public interface RiderStatusPort {

    int markOnlineIfOffline(EntityId riderId, Instant updatedAt);

    int markOffline(List<EntityId> riderIds, Instant updatedAt);
}
