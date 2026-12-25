package com.tomatolive.tracking.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable rider GPS snapshot stored in Redis GEO for low-latency tracking and dispatch.
 */
public record RiderLocation(EntityId riderId, double latitude, double longitude, Instant recordedAt) {

    public RiderLocation {
        Objects.requireNonNull(riderId, "riderId must not be null");
        Objects.requireNonNull(recordedAt, "recordedAt must not be null");
        if (!Double.isFinite(latitude) || latitude < -90.0 || latitude > 90.0) {
            throw new IllegalArgumentException("Latitude must be a finite number between -90 and 90");
        }
        if (!Double.isFinite(longitude) || longitude < -180.0 || longitude > 180.0) {
            throw new IllegalArgumentException("Longitude must be a finite number between -180 and 180");
        }
    }
}
