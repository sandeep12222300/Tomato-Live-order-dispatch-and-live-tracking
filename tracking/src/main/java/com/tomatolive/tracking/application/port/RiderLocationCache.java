package com.tomatolive.tracking.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.tracking.domain.model.RiderLocation;

import java.util.Optional;

/**
 * Outbound port: rider location cache (backed by Redis).
 */
public interface RiderLocationCache {

    void updateLocation(RiderLocation location);

    Optional<RiderLocation> getLocation(EntityId riderId);
}
