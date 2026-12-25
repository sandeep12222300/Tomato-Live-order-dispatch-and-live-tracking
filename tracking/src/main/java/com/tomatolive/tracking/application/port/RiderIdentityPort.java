package com.tomatolive.tracking.application.port;

import com.tomatolive.common.domain.model.EntityId;

/**
 * Verifies that the requested rider ID belongs to the authenticated JWT caller.
 * Keeps tracking independent of auth and security modules.
 */
public interface RiderIdentityPort {

    void verifyCallerOwnsRider(EntityId riderId);
}
