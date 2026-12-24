package com.tomatolive.order.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

/**
 * Spring Data repository for append-only {@link OrderEventEntity} records.
 */
public interface SpringDataOrderEventJpaRepository extends JpaRepository<OrderEventEntity, UUID> {

    List<OrderEventEntity> findByOrderIdOrderByOccurredAtAsc(UUID orderId);
}
