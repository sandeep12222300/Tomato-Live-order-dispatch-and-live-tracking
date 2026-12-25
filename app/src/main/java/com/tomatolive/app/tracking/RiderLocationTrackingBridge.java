package com.tomatolive.app.tracking;

import com.tomatolive.tracking.application.port.LocationUpdateBroadcastPort;
import com.tomatolive.tracking.domain.model.RiderLocation;
import org.springframework.stereotype.Component;

/**
 * Publishes {@code rider_location} and {@code eta_update} events for each active order
 * assigned to the rider whose GPS ping was accepted.
 */
@Component
public class RiderLocationTrackingBridge implements LocationUpdateBroadcastPort {

    private final OrderTrackingService trackingService;

    public RiderLocationTrackingBridge(OrderTrackingService trackingService) {
        this.trackingService = trackingService;
    }

    @Override
    public void broadcastLocationUpdate(RiderLocation location) {
        trackingService.publishRiderLocationForActiveOrders(location.riderId(), location);
    }
}
