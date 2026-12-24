package com.tomatolive.order.infrastructure.persistence;

import com.tomatolive.order.domain.model.OrderStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data repository for {@link OrderEntity}.
 */
public interface SpringDataOrderJpaRepository extends JpaRepository<OrderEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM OrderEntity o WHERE o.id = :id")
    Optional<OrderEntity> findByIdForUpdate(@Param("id") UUID id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE OrderEntity o SET o.status = :status, o.updatedAt = :updatedAt WHERE o.id = :id")
    int updateStatus(@Param("id") UUID id,
                     @Param("status") OrderStatus status,
                     @Param("updatedAt") Instant updatedAt);

    List<OrderEntity> findByCustomerIdOrderByPlacedAtDesc(UUID customerId);

    List<OrderEntity> findByRestaurantIdAndStatusOrderByPlacedAtDesc(UUID restaurantId, OrderStatus status);
}
