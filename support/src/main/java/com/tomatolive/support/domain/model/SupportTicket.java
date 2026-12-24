package com.tomatolive.support.domain.model;

import com.tomatolive.common.domain.model.EntityId;

import java.time.Instant;

/**
 * Support ticket aggregate root.
 */
public final class SupportTicket {

    private final EntityId id;
    private final EntityId customerId;
    private final String subject;
    private final TicketStatus status;
    private final Instant createdAt;

    public SupportTicket(EntityId id,
                         EntityId customerId,
                         String subject,
                         TicketStatus status,
                         Instant createdAt) {
        this.id = id;
        this.customerId = customerId;
        this.subject = subject;
        this.status = status;
        this.createdAt = createdAt;
    }

    public EntityId getId() {
        return id;
    }

    public EntityId getCustomerId() {
        return customerId;
    }

    public String getSubject() {
        return subject;
    }

    public TicketStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
