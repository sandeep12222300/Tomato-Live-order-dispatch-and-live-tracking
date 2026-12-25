package com.tomatolive.tracking.application.port;

import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;
import java.util.List;

/**
 * Outbound port for geospatial nearby-rider queries backed by Redis GEO.
 */
public interface NearbyRiderFinder {

    List<NearbyRider> findNearby(double latitude, double longitude, double radiusKm, int limit);

    record NearbyRider(
            EntityId riderId,
            double latitude,
            double longitude,
            double distanceKm,
            Instant lastSeen) {
    }
}
