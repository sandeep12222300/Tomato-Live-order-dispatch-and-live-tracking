package com.tomatolive.dispatch.infrastructure.persistence;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.dispatch.application.port.DispatchOfferRepository;
import com.tomatolive.dispatch.domain.model.DispatchOffer;
import com.tomatolive.dispatch.domain.model.OfferStatus;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * JPA adapter implementing {@link DispatchOfferRepository}.
 */
@Repository
public class JpaDispatchOfferRepositoryAdapter implements DispatchOfferRepository {

    private final SpringDataDispatchOfferJpaRepository jpaRepository;

    public JpaDispatchOfferRepositoryAdapter(SpringDataDispatchOfferJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public DispatchOffer save(DispatchOffer offer) {
        return toDomain(jpaRepository.saveAndFlush(toEntity(offer)));
    }

    @Override
    public Optional<DispatchOffer> findById(EntityId id) {
        return jpaRepository.findById(id.value()).map(JpaDispatchOfferRepositoryAdapter::toDomain);
    }

    @Override
    public Optional<DispatchOffer> findByIdForUpdate(EntityId id) {
        return jpaRepository.findByIdForUpdate(id.value()).map(JpaDispatchOfferRepositoryAdapter::toDomain);
    }

    @Override
    public List<DispatchOffer> findByRiderId(EntityId riderId) {
        return jpaRepository.findByRiderIdOrderByOfferedAtDesc(riderId.value()).stream()
                .map(JpaDispatchOfferRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    public List<DispatchOffer> findByRiderIdAndStatus(EntityId riderId, OfferStatus status) {
        return jpaRepository.findByRiderIdAndStatusOrderByOfferedAtDesc(riderId.value(), status).stream()
                .map(JpaDispatchOfferRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    public List<DispatchOffer> findPendingExpiredForUpdate(Instant databaseNow) {
        return jpaRepository.findExpiredForUpdate(OfferStatus.PENDING, databaseNow).stream()
                .map(JpaDispatchOfferRepositoryAdapter::toDomain)
                .toList();
    }

    @Override
    public Set<EntityId> findOfferedRiderIdsForOrder(EntityId orderId) {
        return jpaRepository.findOfferedRiderIdsByOrderId(orderId.value()).stream()
                .map(EntityId::of)
                .collect(Collectors.toSet());
    }

    @Override
    public boolean hasPendingOfferForOrder(EntityId orderId) {
        return jpaRepository.existsByOrderIdAndStatus(orderId.value(), OfferStatus.PENDING);
    }

    @Override
    public int cancelOtherPendingOffers(EntityId orderId, EntityId acceptedOfferId, Instant updatedAt) {
        return jpaRepository.cancelOtherPendingOffers(
                orderId.value(),
                acceptedOfferId.value(),
                OfferStatus.PENDING,
                OfferStatus.CANCELLED,
                updatedAt);
    }

    private static DispatchOfferEntity toEntity(DispatchOffer offer) {
        return new DispatchOfferEntity(
                offer.getId().value(),
                offer.getOrderId().value(),
                offer.getRiderId().value(),
                offer.getStatus(),
                offer.getOfferedAt(),
                offer.getExpiresAt(),
                offer.getRespondedAt(),
                offer.getCreatedAt(),
                offer.getUpdatedAt());
    }

    private static DispatchOffer toDomain(DispatchOfferEntity entity) {
        return new DispatchOffer(
                EntityId.of(entity.getId()),
                EntityId.of(entity.getOrderId()),
                EntityId.of(entity.getRiderId()),
                entity.getStatus(),
                entity.getOfferedAt(),
                entity.getExpiresAt(),
                entity.getRespondedAt(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
