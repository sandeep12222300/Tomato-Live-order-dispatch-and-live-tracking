package com.tomatolive.dispatch.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.dispatch.domain.model.RiderAssignment;

import java.util.Optional;

/**
 * Outbound port: rider assignment persistence.
 */
public interface DispatchRepository {

    RiderAssignment save(RiderAssignment assignment);

    Optional<RiderAssignment> findActiveByOrderId(EntityId orderId);
}
