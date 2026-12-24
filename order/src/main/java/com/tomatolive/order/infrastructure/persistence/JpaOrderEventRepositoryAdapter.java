package com.tomatolive.order.infrastructure.persistence;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.order.application.port.OrderEventRepository;
import com.tomatolive.order.domain.model.OrderEvent;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * JPA adapter implementing {@link OrderEventRepository}.
 */
@Repository
public class JpaOrderEventRepositoryAdapter implements OrderEventRepository {

    private final SpringDataOrderJpaRepository orderJpaRepository;
    private final SpringDataOrderEventJpaRepository eventJpaRepository;

    public JpaOrderEventRepositoryAdapter(SpringDataOrderJpaRepository orderJpaRepository,
                                          SpringDataOrderEventJpaRepository eventJpaRepository) {
        this.orderJpaRepository = orderJpaRepository;
        this.eventJpaRepository = eventJpaRepository;
    }

    @Override
    public void save(OrderEvent event) {
        OrderEntity orderRef = orderJpaRepository.getReferenceById(event.orderId().value());
        OrderEventEntity entity = new OrderEventEntity(
                event.id().value(),
                orderRef,
                event.fromStatus(),
                event.toStatus(),
                event.actorUserId() == null ? null : event.actorUserId().value(),
                event.reason(),
                event.payload(),
                event.occurredAt());
        eventJpaRepository.save(entity);
    }

    @Override
    public List<OrderEvent> findByOrderId(EntityId orderId) {
        return eventJpaRepository.findByOrderIdOrderByOccurredAtAsc(orderId.value()).stream()
                .map(e -> new OrderEvent(
                        EntityId.of(e.getId()),
                        EntityId.of(e.getOrder().getId()),
                        e.getFromStatus(),
                        e.getToStatus(),
                        e.getActorUserId() == null ? null : EntityId.of(e.getActorUserId()),
                        e.getReason(),
                        e.getPayload(),
                        e.getOccurredAt()))
                .toList();
    }
}
