package com.tomatolive.app.dispatch;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * Micrometer counters for dispatch offers, assignments, outbox relay, and stream processing.
 */
@Component
public class DispatchMetrics {

    private final Counter offersCreated;
    private final Counter offersAccepted;
    private final Counter offersExpired;
    private final Counter assignmentsCreated;
    private final Counter eventsProcessed;
    private final Counter eventsDlq;
    private final Counter outboxPublished;
    private final Counter outboxFailed;
    private final Counter redispatchRetries;

    public DispatchMetrics(MeterRegistry registry) {
        this.offersCreated = registry.counter("dispatch.offers.created");
        this.offersAccepted = registry.counter("dispatch.offers.accepted");
        this.offersExpired = registry.counter("dispatch.offers.expired");
        this.assignmentsCreated = registry.counter("dispatch.assignments.created");
        this.eventsProcessed = registry.counter("dispatch.events.processed");
        this.eventsDlq = registry.counter("dispatch.events.dlq");
        this.outboxPublished = registry.counter("dispatch.outbox.published");
        this.outboxFailed = registry.counter("dispatch.outbox.failed");
        this.redispatchRetries = registry.counter("dispatch.retries");
    }

    public void offerCreated() {
        offersCreated.increment();
    }

    public void offerAccepted() {
        offersAccepted.increment();
    }

    public void offerExpired(int count) {
        offersExpired.increment(count);
    }

    public void assignmentCreated() {
        assignmentsCreated.increment();
    }

    public void eventProcessed() {
        eventsProcessed.increment();
    }

    public void eventDlq() {
        eventsDlq.increment();
    }

    public void outboxPublished() {
        outboxPublished.increment();
    }

    public void outboxFailed() {
        outboxFailed.increment();
    }

    public void redispatchRetried() {
        redispatchRetries.increment();
    }
}
