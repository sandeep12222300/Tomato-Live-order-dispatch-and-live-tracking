package com.tomatolive.tracking;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.tracking.domain.model.RiderLocation;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RiderLocationTest {

    private static final Instant NOW = Instant.parse("2026-12-25T06:00:00Z");

    @Test
    void acceptsValidCoordinates() {
        EntityId id = EntityId.generate();
        RiderLocation loc = new RiderLocation(id, 12.9716, 77.5946, NOW);
        assertThat(loc.latitude()).isEqualTo(12.9716);
        assertThat(loc.longitude()).isEqualTo(77.5946);
    }

    @Test
    void rejectsOutOfBoundsAndNonFiniteCoordinates() {
        EntityId id = EntityId.generate();
        assertThatThrownBy(() -> new RiderLocation(id, 90.01, 77.0, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RiderLocation(id, -90.01, 77.0, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RiderLocation(id, 12.0, 180.01, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RiderLocation(id, 12.0, -180.01, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RiderLocation(id, Double.NaN, 77.0, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RiderLocation(id, 12.0, Double.POSITIVE_INFINITY, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
