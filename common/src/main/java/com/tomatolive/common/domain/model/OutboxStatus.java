package com.tomatolive.common.domain.model;

/**
 * Lifecycle status for transactional outbox events.
 */
public enum OutboxStatus {
    PENDING,
    PUBLISHED,
    FAILED
}
