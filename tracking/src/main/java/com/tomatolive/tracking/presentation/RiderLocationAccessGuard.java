package com.tomatolive.tracking.presentation;

import com.tomatolive.common.domain.model.EntityId;

/**
 * Authorization port controlling who may read a rider's live coordinates.
 */
public interface RiderLocationAccessGuard {

    void verifyCanReadRiderLocation(EntityId riderId);
}
