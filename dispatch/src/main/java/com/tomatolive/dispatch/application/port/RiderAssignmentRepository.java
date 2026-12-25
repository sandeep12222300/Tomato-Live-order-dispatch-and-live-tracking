package com.tomatolive.dispatch.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.dispatch.domain.model.RiderAssignment;

import java.util.Optional;

/**
 * Repository port for rider assignments.
 */
public interface RiderAssignmentRepository {

    RiderAssignment save(RiderAssignment assignment);

    Optional<RiderAssignment> findById(EntityId id);

    Optional<RiderAssignment> findActiveByOrderId(EntityId orderId);

    int countActiveByRiderId(EntityId riderId);
}
