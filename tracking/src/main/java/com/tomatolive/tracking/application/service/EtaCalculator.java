package com.tomatolive.tracking.application.service;

import com.tomatolive.tracking.application.port.RoutingDistanceProvider;
import com.tomatolive.tracking.domain.model.RiderLocation;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Pure ETA estimator that never mutates order status.
 *
 * <p>Uses road distance when a {@link RoutingDistanceProvider} returns a value.
 * Otherwise applies the Haversine great-circle distance multiplied by a 1.3x urban road factor
 * divided by an assumed average speed of 25 km/h. Explicitly flags missing or stale (>60s) GPS data.
 */
public final class EtaCalculator {

    private static final double EARTH_RADIUS_KM = 6371.0;
    private static final double ROAD_FACTOR = 1.3;
    private static final double AVERAGE_SPEED_KMH = 25.0;
    private static final Duration STALE_GPS_THRESHOLD = Duration.ofSeconds(60);

    private final RoutingDistanceProvider routingProvider;

    public EtaCalculator() {
        this(null);
    }

    public EtaCalculator(RoutingDistanceProvider routingProvider) {
        this.routingProvider = routingProvider;
    }

    public EtaEstimate estimate(RiderLocation riderLocation,
                                Double destinationLat,
                                Double destinationLon,
                                Instant now) {
        if (riderLocation == null) {
            return EtaEstimate.unavailable("GPS_UNAVAILABLE");
        }
        if (Duration.between(riderLocation.recordedAt(), now).compareTo(STALE_GPS_THRESHOLD) > 0) {
            return EtaEstimate.unavailable("GPS_STALE");
        }
        if (destinationLat == null || destinationLon == null) {
            return EtaEstimate.unavailable("DESTINATION_COORDINATES_UNAVAILABLE");
        }

        String method = "HAVERSINE_APPROXIMATION";
        double distanceKm;
        Optional<Double> roadDistance = routingProvider == null
                ? Optional.empty()
                : routingProvider.roadDistanceKm(
                        riderLocation.latitude(), riderLocation.longitude(), destinationLat, destinationLon);
        if (roadDistance.isPresent() && roadDistance.get() >= 0.0) {
            distanceKm = roadDistance.get();
            method = "ROUTING_PROVIDER";
        } else {
            distanceKm = haversineKm(
                    riderLocation.latitude(), riderLocation.longitude(), destinationLat, destinationLon) * ROAD_FACTOR;
        }

        double roundedDistance = Math.round(distanceKm * 100.0) / 100.0;
        int etaMinutes = Math.max(1, (int) Math.ceil((distanceKm / AVERAGE_SPEED_KMH) * 60.0));
        return new EtaEstimate(true, null, etaMinutes, roundedDistance, method);
    }

    static double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_KM * c;
    }

    public record EtaEstimate(
            boolean available,
            String reason,
            Integer etaMinutes,
            Double distanceKm,
            String method) {

        public static EtaEstimate unavailable(String reason) {
            return new EtaEstimate(false, reason, null, null, null);
        }
    }
}
