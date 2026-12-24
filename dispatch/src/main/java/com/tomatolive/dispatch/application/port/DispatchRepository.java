package com.tomatolive.dispatch.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.dispatch.domain.model.DispatchAssignment;

import java.util.Optional;

/**
 * Outbound port: dispatch persistence.
 */
public interface DispatchRepository {

    DispatchAssignment save(DispatchAssignment assignment);

    Optional<DispatchAssignment> findByOrderId(EntityId orderId);
}
