package com.tomatolive.app.dispatch;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically expires timed-out dispatch offers and dispatches to the next eligible rider.
 */
@Component
public class OfferExpirationScheduler {

    private final DispatchEngineService dispatchEngineService;

    public OfferExpirationScheduler(DispatchEngineService dispatchEngineService) {
        this.dispatchEngineService = dispatchEngineService;
    }

    @Scheduled(fixedDelayString = "${tomatolive.dispatch.expiration-sweep-ms:5000}")
    public void sweep() {
        dispatchEngineService.expireAndRedispatch();
        dispatchEngineService.redispatchUnassignedReadyOrders(50);
    }
}
