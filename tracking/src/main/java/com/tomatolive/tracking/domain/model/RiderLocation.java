package com.tomatolive.tracking.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;

/**
 * Represents a rider's last known location snapshot.
 * Stored in Redis for low-latency reads.
 */
public record RiderLocation(EntityId riderId, double latitude, double longitude, Instant recordedAt) {

    public RiderLocation {
        if (latitude < -90 || latitude > 90) {
            throw new IllegalArgumentException("Latitude must be between -90 and 90");
        }
        if (longitude < -180 || longitude > 180) {
            throw new IllegalArgumentException("Longitude must be between -180 and 180");
        }
    }
}
