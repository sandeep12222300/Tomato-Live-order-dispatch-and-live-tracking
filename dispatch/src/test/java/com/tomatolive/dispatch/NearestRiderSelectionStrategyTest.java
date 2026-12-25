package com.tomatolive.dispatch;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.dispatch.application.port.RiderSelectionStrategy.RiderCandidate;
import com.tomatolive.dispatch.application.service.NearestRiderSelectionStrategy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class NearestRiderSelectionStrategyTest {

    private final NearestRiderSelectionStrategy strategy = new NearestRiderSelectionStrategy();

    @Test
    void selectsNearestOnlineRiderWithRemainingCapacity() {
        EntityId offlineClosest = EntityId.generate();
        EntityId fullCloser = EntityId.generate();
        EntityId alreadyOffered = EntityId.generate();
        EntityId eligibleWinner = EntityId.generate();
        EntityId eligibleFarther = EntityId.generate();

        List<RiderCandidate> candidates = List.of(
                new RiderCandidate(offlineClosest, 0.2, false, 2, 0),
                new RiderCandidate(fullCloser, 0.5, true, 1, 1),
                new RiderCandidate(alreadyOffered, 0.8, true, 2, 0),
                new RiderCandidate(eligibleFarther, 3.0, true, 2, 0),
                new RiderCandidate(eligibleWinner, 1.5, true, 2, 1));

        Optional<RiderCandidate> selected = strategy.selectNext(candidates, Set.of(alreadyOffered));
        assertThat(selected).isPresent();
        assertThat(selected.get().riderId()).isEqualTo(eligibleWinner);
    }

    @Test
    void returnsEmptyWhenNoEligibleRiderExists() {
        List<RiderCandidate> candidates = List.of(
                new RiderCandidate(EntityId.generate(), 1.0, false, 2, 0),
                new RiderCandidate(EntityId.generate(), 1.2, true, 1, 1));

        assertThat(strategy.selectNext(candidates, Set.of())).isEmpty();
    }
}
