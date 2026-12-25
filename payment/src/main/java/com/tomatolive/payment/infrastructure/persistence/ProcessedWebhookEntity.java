package com.tomatolive.payment.infrastructure.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

/**
 * JPA mapping for the {@code processed_webhooks} deduplication table.
 */
@Entity
@Table(name = "processed_webhooks",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_processed_webhooks_provider_event",
                columnNames = {"provider", "external_event_id"}))
public class ProcessedWebhookEntity {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "provider", nullable = false, length = 64)
    private String provider;

    @Column(name = "external_event_id", nullable = false, length = 128)
    private String externalEventId;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @Column(name = "payload_hash", nullable = false, length = 64)
    private String payloadHash;

    @Column(name = "processed_at", nullable = false, updatable = false)
    private Instant processedAt;

    protected ProcessedWebhookEntity() {
    }

    public ProcessedWebhookEntity(UUID id,
                                  String provider,
                                  String externalEventId,
                                  String eventType,
                                  String payloadHash,
                                  Instant processedAt) {
        this.id = id;
        this.provider = provider;
        this.externalEventId = externalEventId;
        this.eventType = eventType;
        this.payloadHash = payloadHash;
        this.processedAt = processedAt;
    }

    public UUID getId() {
        return id;
    }

    public String getProvider() {
        return provider;
    }

    public String getExternalEventId() {
        return externalEventId;
    }

    public String getEventType() {
        return eventType;
    }

    public String getPayloadHash() {
        return payloadHash;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }
}
