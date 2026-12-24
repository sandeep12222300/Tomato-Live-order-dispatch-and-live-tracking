package com.tomatolive.order.application.port;

import java.time.Instant;
import java.util.Optional;

/**
 * Outbound port: idempotency key persistence for safe retries and payload conflict detection.
 */
public interface OrderIdempotencyPort {

    Optional<StoredIdempotencyResponse> find(String scope, String keyValue);

    void store(String scope,
               String keyValue,
               String requestHash,
               int responseStatus,
               String responseBody,
               Instant createdAt,
               Instant expiresAt);

    record StoredIdempotencyResponse(String requestHash, int responseStatus, String responseBody) {
    }
}
