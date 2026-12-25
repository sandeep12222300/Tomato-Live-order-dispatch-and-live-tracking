package com.tomatolive.tracking.application.port;

import com.tomatolive.tracking.domain.model.TrackingEvent;

/**
 * Outbound port for publishing real-time tracking events across application instances.
 */
public interface TrackingEventPublisher {

    void publish(TrackingEvent event);
}
