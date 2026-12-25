package com.tomatolive.dispatch.infrastructure.persistence;

import com.tomatolive.dispatch.domain.model.AssignmentStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

/**
 * Spring Data repository for {@link RiderAssignmentEntity}.
 */
public interface SpringDataRiderAssignmentJpaRepository extends JpaRepository<RiderAssignmentEntity, UUID> {

    Optional<RiderAssignmentEntity> findFirstByOrderIdAndStatusIn(
            UUID orderId, Collection<AssignmentStatus> statuses);

    @Query("SELECT COUNT(a) FROM RiderAssignmentEntity a WHERE a.riderId = :riderId AND a.status IN :statuses")
    int countByRiderIdAndStatusIn(@Param("riderId") UUID riderId,
                                  @Param("statuses") Collection<AssignmentStatus> statuses);
}
