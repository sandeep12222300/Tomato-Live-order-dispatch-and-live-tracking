package com.tomatolive.order.infrastructure.persistence;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.order.application.port.OrderRepository;
import com.tomatolive.order.domain.model.Order;
import com.tomatolive.order.domain.model.OrderItem;
import com.tomatolive.order.domain.model.OrderStatus;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * JPA adapter implementing {@link OrderRepository}.
 */
@Repository
public class JpaOrderRepositoryAdapter implements OrderRepository {

    private final SpringDataOrderJpaRepository orderJpaRepository;
    private final SpringDataOrderItemJpaRepository itemJpaRepository;

    public JpaOrderRepositoryAdapter(SpringDataOrderJpaRepository orderJpaRepository,
                                     SpringDataOrderItemJpaRepository itemJpaRepository) {
        this.orderJpaRepository = orderJpaRepository;
        this.itemJpaRepository = itemJpaRepository;
    }

    @Override
    public Order save(Order order) {
        OrderEntity entity = new OrderEntity(
                order.getId().value(),
                order.getCustomerId().value(),
                order.getRestaurantId().value(),
                order.getStatus(),
                order.getPaymentStatus(),
                null,
                order.getDeliveryAddress(),
                order.getDeliveryLatitude(),
                order.getDeliveryLongitude(),
                order.getCurrency(),
                order.getSubtotalAmount(),
                order.getDeliveryFee(),
                order.getTaxAmount(),
                order.getTotalAmount(),
                order.getPlacedAt(),
                order.getCreatedAt(),
                order.getUpdatedAt());
        OrderEntity savedOrder = orderJpaRepository.save(entity);

        List<OrderItemEntity> itemEntities = order.getItems().stream()
                .map(item -> new OrderItemEntity(
                        UUID.randomUUID(),
                        savedOrder,
                        item.menuItemId(),
                        item.name(),
                        item.quantity(),
                        item.unitPrice(),
                        item.lineTotal(),
                        order.getCreatedAt()))
                .toList();
        itemJpaRepository.saveAll(itemEntities);
        return toDomain(savedOrder, itemEntities);
    }

    @Override
    public Optional<Order> findById(EntityId id) {
        return orderJpaRepository.findById(id.value())
                .map(entity -> toDomain(entity, itemJpaRepository.findByOrderId(entity.getId())));
    }

    @Override
    public Optional<Order> findByIdForUpdate(EntityId id) {
        return orderJpaRepository.findByIdForUpdate(id.value())
                .map(entity -> toDomain(entity, itemJpaRepository.findByOrderId(entity.getId())));
    }

    @Override
    public Order updateStatus(EntityId id, OrderStatus status, Instant updatedAt) {
        orderJpaRepository.updateStatus(id.value(), status, updatedAt);
        OrderEntity reloaded = orderJpaRepository.findById(id.value())
                .orElseThrow(() -> new IllegalStateException("Order vanished during status update: " + id));
        return toDomain(reloaded, itemJpaRepository.findByOrderId(reloaded.getId()));
    }

    @Override
    public List<Order> findByCustomerId(EntityId customerId) {
        return orderJpaRepository.findByCustomerIdOrderByPlacedAtDesc(customerId.value()).stream()
                .map(entity -> toDomain(entity, itemJpaRepository.findByOrderId(entity.getId())))
                .toList();
    }

    @Override
    public List<Order> findByRestaurantIdAndStatus(EntityId restaurantId, OrderStatus status) {
        return orderJpaRepository.findByRestaurantIdAndStatusOrderByPlacedAtDesc(restaurantId.value(), status).stream()
                .map(entity -> toDomain(entity, itemJpaRepository.findByOrderId(entity.getId())))
                .toList();
    }

    private static Order toDomain(OrderEntity entity, List<OrderItemEntity> itemEntities) {
        List<OrderItem> items = itemEntities.stream()
                .map(i -> new OrderItem(i.getMenuItemId(), i.getName(), i.getQuantity(), i.getUnitPrice()))
                .toList();
        return new Order(
                EntityId.of(entity.getId()),
                EntityId.of(entity.getCustomerId()),
                EntityId.of(entity.getRestaurantId()),
                entity.getStatus(),
                entity.getPaymentStatus(),
                entity.getDeliveryAddress(),
                entity.getDeliveryLatitude(),
                entity.getDeliveryLongitude(),
                entity.getCurrency(),
                items,
                entity.getSubtotalAmount(),
                entity.getDeliveryFee(),
                entity.getTaxAmount(),
                entity.getTotalAmount(),
                entity.getPlacedAt(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
