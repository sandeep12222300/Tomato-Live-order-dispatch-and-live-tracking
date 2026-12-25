package com.tomatolive.tracking.application.port;

import java.util.Optional;

/**
 * Optional routing-provider port for computing road distance in kilometers.
 * When absent or unavailable, ETA falls back to the documented Haversine approximation.
 */
public interface RoutingDistanceProvider {

    Optional<Double> roadDistanceKm(double fromLat, double fromLon, double toLat, double toLon);
}
