package com.tomatolive.tracking.domain.model;

/**
 * Controlled SSE event names emitted on order tracking streams.
 */
public enum TrackingEventType {
    RIDER_LOCATION("rider_location"),
    ORDER_STATUS("order_status"),
    ETA_UPDATE("eta_update");

    private final String wireName;

    TrackingEventType(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }
}
