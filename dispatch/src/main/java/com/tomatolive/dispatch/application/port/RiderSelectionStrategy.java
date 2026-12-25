package com.tomatolive.dispatch.application.port;

import com.tomatolive.common.domain.model.EntityId;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Strategy interface for choosing the next eligible rider to receive an order offer.
 */
public interface RiderSelectionStrategy {

    Optional<RiderCandidate> selectNext(List<RiderCandidate> candidates, Set<EntityId> excludedRiderIds);

    record RiderCandidate(
            EntityId riderId,
            double distanceKm,
            boolean online,
            int maxCapacity,
            int activeAssignments) {

        public boolean hasRemainingCapacity() {
            return activeAssignments < maxCapacity;
        }
    }
}
