package com.tomatolive.tracking;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.tracking.application.service.EtaCalculator;
import com.tomatolive.tracking.application.service.EtaCalculator.EtaEstimate;
import com.tomatolive.tracking.domain.model.RiderLocation;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class EtaCalculatorTest {

    private static final Instant NOW = Instant.parse("2026-12-25T07:00:00Z");

    @Test
    void handlesMissingAndStaleGpsExplicitly() {
        EtaCalculator calculator = new EtaCalculator();

        EtaEstimate missing = calculator.estimate(null, 12.9716, 77.5946, NOW);
        assertThat(missing.available()).isFalse();
        assertThat(missing.reason()).isEqualTo("GPS_UNAVAILABLE");

        RiderLocation staleLoc = new RiderLocation(EntityId.generate(), 12.97, 77.59, NOW.minusSeconds(61));
        EtaEstimate stale = calculator.estimate(staleLoc, 12.9716, 77.5946, NOW);
        assertThat(stale.available()).isFalse();
        assertThat(stale.reason()).isEqualTo("GPS_STALE");
    }

    @Test
    void usesHaversineApproximationWhenNoRoutingProviderExists() {
        EtaCalculator calculator = new EtaCalculator();
        RiderLocation fresh = new RiderLocation(EntityId.generate(), 12.9716, 77.5946, NOW.minusSeconds(10));

        EtaEstimate estimate = calculator.estimate(fresh, 12.9916, 77.6146, NOW);
        assertThat(estimate.available()).isTrue();
        assertThat(estimate.method()).isEqualTo("HAVERSINE_APPROXIMATION");
        assertThat(estimate.distanceKm()).isGreaterThan(3.0);
        assertThat(estimate.etaMinutes()).isPositive();
    }

    @Test
    void prefersRoutingProviderRoadDistanceWhenAvailable() {
        EtaCalculator calculator = new EtaCalculator((a, b, c, d) -> Optional.of(5.0));
        RiderLocation fresh = new RiderLocation(EntityId.generate(), 12.9716, 77.5946, NOW.minusSeconds(5));

        EtaEstimate estimate = calculator.estimate(fresh, 12.9916, 77.6146, NOW);
        assertThat(estimate.available()).isTrue();
        assertThat(estimate.method()).isEqualTo("ROUTING_PROVIDER");
        assertThat(estimate.distanceKm()).isEqualTo(5.0);
        assertThat(estimate.etaMinutes()).isEqualTo(12);
    }
}
