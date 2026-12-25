package com.tomatolive.payment.infrastructure.persistence;

import com.tomatolive.payment.application.port.ProcessedWebhookRepository;
import com.tomatolive.payment.domain.model.ProcessedWebhook;
import org.springframework.stereotype.Repository;

/**
 * JPA adapter implementing {@link ProcessedWebhookRepository}.
 */
@Repository
public class JpaProcessedWebhookRepositoryAdapter implements ProcessedWebhookRepository {

    private final SpringDataProcessedWebhookJpaRepository jpaRepository;

    public JpaProcessedWebhookRepositoryAdapter(SpringDataProcessedWebhookJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public boolean existsByProviderAndExternalEventId(String provider, String externalEventId) {
        return jpaRepository.existsByProviderAndExternalEventId(provider, externalEventId);
    }

    @Override
    public void recordProcessedAndFlush(ProcessedWebhook webhook) {
        ProcessedWebhookEntity entity = new ProcessedWebhookEntity(
                webhook.id().value(),
                webhook.provider(),
                webhook.externalEventId(),
                webhook.eventType(),
                webhook.payloadHash(),
                webhook.processedAt());
        jpaRepository.saveAndFlush(entity);
    }
}
