package com.tomatolive.payment.application.port;

import com.tomatolive.payment.domain.model.ProcessedWebhook;

/**
 * Outbound port: processed webhook deduplication backed by a PostgreSQL unique constraint.
 */
public interface ProcessedWebhookRepository {

    boolean existsByProviderAndExternalEventId(String provider, String externalEventId);

    void recordProcessedAndFlush(ProcessedWebhook webhook);
}
