package com.tomatolive.rider;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.rider.domain.model.Rider;
import com.tomatolive.rider.domain.model.RiderStatus;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RiderTest {

    private static final Instant NOW = Instant.parse("2026-12-24T07:00:00Z");

    @Test
    void zeroOrNegativeCapacityThrows() {
        assertThatThrownBy(() -> new Rider(
                EntityId.generate(), EntityId.generate(), "Raj", "9999999999",
                RiderStatus.AVAILABLE, 0, 0, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new Rider(
                EntityId.generate(), EntityId.generate(), "Raj", "9999999999",
                RiderStatus.AVAILABLE, -2, 0, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void activeOrdersExceedingCapacityThrows() {
        assertThatThrownBy(() -> new Rider(
                EntityId.generate(), EntityId.generate(), "Raj", "9999999999",
                RiderStatus.ON_DELIVERY, 2, 3, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void hasCapacityReflectsCurrentLoad() {
        Rider available = new Rider(
                EntityId.generate(), EntityId.generate(), "Raj", "9999999999",
                RiderStatus.AVAILABLE, 2, 1, NOW, NOW);
        Rider full = new Rider(
                EntityId.generate(), EntityId.generate(), "Raj", "9999999998",
                RiderStatus.ON_DELIVERY, 2, 2, NOW, NOW);

        assertThat(available.hasCapacity()).isTrue();
        assertThat(full.hasCapacity()).isFalse();
    }
}
