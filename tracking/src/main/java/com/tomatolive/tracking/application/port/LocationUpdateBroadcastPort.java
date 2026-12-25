package com.tomatolive.tracking.application.port;

import com.tomatolive.tracking.domain.model.RiderLocation;

/**
 * Outbound hook broadcasting an accepted rider GPS ping to active order tracking streams.
 */
public interface LocationUpdateBroadcastPort {

    void broadcastLocationUpdate(RiderLocation location);
}
