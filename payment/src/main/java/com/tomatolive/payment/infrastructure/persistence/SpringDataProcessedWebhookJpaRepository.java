package com.tomatolive.payment.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

/**
 * Spring Data repository for {@link ProcessedWebhookEntity}.
 */
public interface SpringDataProcessedWebhookJpaRepository extends JpaRepository<ProcessedWebhookEntity, UUID> {

    boolean existsByProviderAndExternalEventId(String provider, String externalEventId);
}
