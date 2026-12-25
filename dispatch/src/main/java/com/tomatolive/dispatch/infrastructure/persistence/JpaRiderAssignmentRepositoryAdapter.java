package com.tomatolive.dispatch.infrastructure.persistence;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.dispatch.application.port.RiderAssignmentRepository;
import com.tomatolive.dispatch.domain.model.AssignmentStatus;
import com.tomatolive.dispatch.domain.model.RiderAssignment;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * JPA adapter implementing {@link RiderAssignmentRepository}.
 */
@Repository
public class JpaRiderAssignmentRepositoryAdapter implements RiderAssignmentRepository {

    private static final List<AssignmentStatus> ACTIVE_STATUSES =
            List.of(AssignmentStatus.ACTIVE, AssignmentStatus.PICKED_UP);

    private final SpringDataRiderAssignmentJpaRepository assignmentJpaRepository;
    private final SpringDataDispatchOfferJpaRepository offerJpaRepository;

    public JpaRiderAssignmentRepositoryAdapter(SpringDataRiderAssignmentJpaRepository assignmentJpaRepository,
                                               SpringDataDispatchOfferJpaRepository offerJpaRepository) {
        this.assignmentJpaRepository = assignmentJpaRepository;
        this.offerJpaRepository = offerJpaRepository;
    }

    @Override
    public RiderAssignment save(RiderAssignment assignment) {
        DispatchOfferEntity offerRef = assignment.getOfferId() == null
                ? null
                : offerJpaRepository.getReferenceById(assignment.getOfferId().value());
        RiderAssignmentEntity entity = new RiderAssignmentEntity(
                assignment.getId().value(),
                assignment.getOrderId().value(),
                assignment.getRiderId().value(),
                offerRef,
                assignment.getStatus(),
                assignment.getAssignedAt(),
                assignment.getPickedUpAt(),
                assignment.getCompletedAt(),
                assignment.getCreatedAt(),
                assignment.getUpdatedAt());
        return toDomain(assignmentJpaRepository.saveAndFlush(entity));
    }

    @Override
    public Optional<RiderAssignment> findById(EntityId id) {
        return assignmentJpaRepository.findById(id.value()).map(JpaRiderAssignmentRepositoryAdapter::toDomain);
    }

    @Override
    public Optional<RiderAssignment> findActiveByOrderId(EntityId orderId) {
        return assignmentJpaRepository.findFirstByOrderIdAndStatusIn(orderId.value(), ACTIVE_STATUSES)
                .map(JpaRiderAssignmentRepositoryAdapter::toDomain);
    }

    @Override
    public int countActiveByRiderId(EntityId riderId) {
        return assignmentJpaRepository.countByRiderIdAndStatusIn(riderId.value(), ACTIVE_STATUSES);
    }

    private static RiderAssignment toDomain(RiderAssignmentEntity entity) {
        return new RiderAssignment(
                EntityId.of(entity.getId()),
                EntityId.of(entity.getOrderId()),
                EntityId.of(entity.getRiderId()),
                entity.getOffer() == null ? null : EntityId.of(entity.getOffer().getId()),
                entity.getStatus(),
                entity.getAssignedAt(),
                entity.getPickedUpAt(),
                entity.getCompletedAt(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
