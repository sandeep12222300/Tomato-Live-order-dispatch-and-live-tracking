package com.tomatolive.dispatch.application.service;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.dispatch.application.port.RiderSelectionStrategy;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Selects the nearest online rider with remaining capacity who has not already been offered the order.
 */
@Component
public class NearestRiderSelectionStrategy implements RiderSelectionStrategy {

    private static final Comparator<RiderCandidate> BY_DISTANCE_THEN_ID = Comparator
            .comparingDouble(RiderCandidate::distanceKm)
            .thenComparing(c -> c.riderId().toString());

    @Override
    public Optional<RiderCandidate> selectNext(List<RiderCandidate> candidates, Set<EntityId> excludedRiderIds) {
        if (candidates == null || candidates.isEmpty()) {
            return Optional.empty();
        }
        Set<EntityId> excluded = excludedRiderIds == null ? Set.of() : excludedRiderIds;
        return candidates.stream()
                .filter(c -> !excluded.contains(c.riderId()))
                .filter(RiderCandidate::online)
                .filter(RiderCandidate::hasRemainingCapacity)
                .min(BY_DISTANCE_THEN_ID);
    }
}
