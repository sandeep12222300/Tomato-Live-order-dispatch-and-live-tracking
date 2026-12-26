package com.tomatolive.dispatch.infrastructure.persistence;

import com.tomatolive.dispatch.domain.model.OfferStatus;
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
 * Spring Data repository for {@link DispatchOfferEntity}.
 */
public interface SpringDataDispatchOfferJpaRepository extends JpaRepository<DispatchOfferEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM DispatchOfferEntity o WHERE o.id = :id")
    Optional<DispatchOfferEntity> findByIdForUpdate(@Param("id") UUID id);

    List<DispatchOfferEntity> findByRiderIdOrderByOfferedAtDesc(UUID riderId);

    List<DispatchOfferEntity> findByRiderIdAndStatusOrderByOfferedAtDesc(UUID riderId, OfferStatus status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT o FROM DispatchOfferEntity o WHERE o.status = :status AND o.expiresAt <= :now")
    List<DispatchOfferEntity> findExpiredForUpdate(@Param("status") OfferStatus status,
                                                   @Param("now") Instant now);

    @Query("SELECT o.riderId FROM DispatchOfferEntity o WHERE o.orderId = :orderId")
    List<UUID> findOfferedRiderIdsByOrderId(@Param("orderId") UUID orderId);

    boolean existsByOrderIdAndStatus(UUID orderId, OfferStatus status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            UPDATE DispatchOfferEntity o
            SET o.status = :cancelledStatus, o.updatedAt = :updatedAt
            WHERE o.orderId = :orderId AND o.status = :pendingStatus AND o.id <> :acceptedOfferId
            """)
    int cancelOtherPendingOffers(@Param("orderId") UUID orderId,
                                 @Param("acceptedOfferId") UUID acceptedOfferId,
                                 @Param("pendingStatus") OfferStatus pendingStatus,
                                 @Param("cancelledStatus") OfferStatus cancelledStatus,
                                 @Param("updatedAt") Instant updatedAt);
}
