package com.tomatolive.app.dispatch;

import com.tomatolive.app.tracking.OrderTrackingService;
import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.DuplicateResourceException;
import com.tomatolive.common.domain.exception.ResourceNotFoundException;
import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.dispatch.application.port.DispatchOfferRepository;
import com.tomatolive.dispatch.application.port.RiderAssignmentRepository;
import com.tomatolive.dispatch.domain.model.AssignmentStatus;
import com.tomatolive.dispatch.domain.model.DispatchOffer;
import com.tomatolive.dispatch.domain.model.OfferStatus;
import com.tomatolive.dispatch.domain.model.RiderAssignment;
import com.tomatolive.order.domain.model.OrderStatus;
import com.tomatolive.order.infrastructure.persistence.OrderEntity;
import com.tomatolive.order.infrastructure.persistence.OrderEventEntity;
import com.tomatolive.rider.domain.model.RiderStatus;
import com.tomatolive.rider.infrastructure.persistence.RiderEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Concurrency-safe transactional offer acceptance coordinator.
 *
 * <p>Enforces strict deadlock-free lock acquisition order:
 * {@code orders} -> {@code riders} -> {@code dispatch_offers}.
 * Uses database time for expiration checks and never calls Redis or external services while locked.
 */
@Service
public class OfferAcceptanceService {

    private final JdbcTemplate jdbcTemplate;
    private final EntityManager entityManager;
    private final DispatchOfferRepository offerRepository;
    private final RiderAssignmentRepository assignmentRepository;
    private final DispatchMetrics metrics;
    private final TransactionTemplate transactionTemplate;
    private final OrderTrackingService trackingService;

    public OfferAcceptanceService(JdbcTemplate jdbcTemplate,
                                  EntityManager entityManager,
                                  DispatchOfferRepository offerRepository,
                                  RiderAssignmentRepository assignmentRepository,
                                  DispatchMetrics metrics,
                                  TransactionTemplate transactionTemplate,
                                  OrderTrackingService trackingService) {
        this.jdbcTemplate = jdbcTemplate;
        this.entityManager = entityManager;
        this.offerRepository = offerRepository;
        this.assignmentRepository = assignmentRepository;
        this.metrics = metrics;
        this.transactionTemplate = transactionTemplate;
        this.trackingService = trackingService;
    }

    public AcceptanceResult acceptOffer(UUID riderId, UUID offerId, UUID callerUserId) {
        AcceptanceResult result;
        try {
            result = transactionTemplate.execute(status -> acceptInTransaction(riderId, offerId, callerUserId));
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateResourceException("Order already has an active assignment");
        }
        if (result != null) {
            trackingService.publishRiderAssignedWithInitialEta(
                    UUID.fromString(result.orderId()), riderId, result.assignedAt());
        }
        return result;
    }

    private AcceptanceResult acceptInTransaction(UUID riderId, UUID offerId, UUID callerUserId) {
        // Non-locking lookup to establish consistent lock order: orders -> riders -> dispatch_offers
        OfferLookup lookup = findOfferLookup(offerId);
        if (!lookup.riderId().equals(riderId)) {
            throw new AccessDeniedException("Offer does not belong to rider");
        }

        // 1. Lock order row
        OrderEntity order = entityManager.find(OrderEntity.class, lookup.orderId(), LockModeType.PESSIMISTIC_WRITE);
        if (order == null) {
            throw new ResourceNotFoundException("Order", lookup.orderId().toString());
        }

        // 2. Lock rider row
        RiderEntity rider = entityManager.find(RiderEntity.class, riderId, LockModeType.PESSIMISTIC_WRITE);
        if (rider == null) {
            throw new ResourceNotFoundException("Rider", riderId.toString());
        }
        if (callerUserId != null && !rider.getUserId().equals(callerUserId)) {
            throw new AccessDeniedException("Rider identity does not match authenticated token");
        }

        // 3. Lock offer row
        DispatchOffer offer = offerRepository.findByIdForUpdate(EntityId.of(offerId))
                .orElseThrow(() -> new ResourceNotFoundException("DispatchOffer", offerId.toString()));

        Instant dbNow = fetchDatabaseNow();

        // Validate offer belongs to rider, is PENDING, and has not expired (database clock)
        if (!offer.getRiderId().value().equals(riderId)) {
            throw new AccessDeniedException("Offer does not belong to rider");
        }
        offer.getStatus().requireTransitionTo(OfferStatus.ACCEPTED);
        if (!offer.getExpiresAt().isAfter(dbNow)) {
            throw new DuplicateResourceException("Dispatch offer has expired");
        }

        // Validate order is READY and unassigned
        if (order.getStatus() != OrderStatus.READY) {
            throw new DuplicateResourceException("Order is no longer READY for assignment");
        }
        if (assignmentRepository.findActiveByOrderId(EntityId.of(order.getId())).isPresent()) {
            throw new DuplicateResourceException("Order already has an active assignment");
        }

        // Validate rider is online and has remaining capacity
        if (rider.getStatus() == RiderStatus.OFFLINE) {
            throw new DuplicateResourceException("Rider is offline");
        }
        int activeCount = assignmentRepository.countActiveByRiderId(EntityId.of(riderId));
        if (activeCount >= rider.getMaxCapacity()) {
            throw new DuplicateResourceException("Rider has no remaining capacity");
        }

        // Atomic state mutations inside the single PostgreSQL transaction
        DispatchOffer acceptedOffer = new DispatchOffer(
                offer.getId(),
                offer.getOrderId(),
                offer.getRiderId(),
                OfferStatus.ACCEPTED,
                offer.getOfferedAt(),
                offer.getExpiresAt(),
                dbNow,
                offer.getCreatedAt(),
                dbNow);
        offerRepository.save(acceptedOffer);
        offerRepository.cancelOtherPendingOffers(offer.getOrderId(), offer.getId(), dbNow);

        RiderAssignment assignment = new RiderAssignment(
                EntityId.generate(),
                EntityId.of(order.getId()),
                EntityId.of(riderId),
                offer.getId(),
                AssignmentStatus.ACTIVE,
                dbNow,
                null,
                null,
                dbNow,
                dbNow);
        RiderAssignment savedAssignment = assignmentRepository.save(assignment);

        int newActiveCount = activeCount + 1;
        RiderStatus newRiderStatus = newActiveCount >= rider.getMaxCapacity()
                ? RiderStatus.ON_DELIVERY
                : rider.getStatus();
        jdbcTemplate.update(
                "UPDATE riders SET active_order_count = ?, status = ?, updated_at = ? WHERE id = ?",
                newActiveCount, newRiderStatus.name(), Timestamp.from(dbNow), riderId);

        jdbcTemplate.update(
                "UPDATE orders SET status = 'ASSIGNED', updated_at = ? WHERE id = ?",
                Timestamp.from(dbNow), order.getId());

        OrderEntity orderRef = entityManager.getReference(OrderEntity.class, order.getId());
        entityManager.persist(new OrderEventEntity(
                UUID.randomUUID(),
                orderRef,
                OrderStatus.READY,
                OrderStatus.ASSIGNED,
                callerUserId,
                "Rider accepted offer " + offerId,
                null,
                dbNow));

        metrics.offerAccepted();
        metrics.assignmentCreated();

        return new AcceptanceResult(
                savedAssignment.getId().toString(),
                offer.getId().toString(),
                order.getId().toString(),
                riderId.toString(),
                savedAssignment.getStatus().name(),
                OrderStatus.ASSIGNED.name(),
                dbNow);
    }

    private OfferLookup findOfferLookup(UUID offerId) {
        List<OfferLookup> rows = jdbcTemplate.query(
                "SELECT order_id, rider_id FROM dispatch_offers WHERE id = ?",
                (rs, rowNum) -> new OfferLookup(
                        rs.getObject("order_id", UUID.class),
                        rs.getObject("rider_id", UUID.class)),
                offerId);
        if (rows.isEmpty()) {
            throw new ResourceNotFoundException("DispatchOffer", offerId.toString());
        }
        return rows.getFirst();
    }

    private Instant fetchDatabaseNow() {
        Timestamp ts = jdbcTemplate.queryForObject("SELECT CURRENT_TIMESTAMP", Timestamp.class);
        return ts == null ? Instant.now() : ts.toInstant();
    }

    private record OfferLookup(UUID orderId, UUID riderId) {
    }

    public record AcceptanceResult(
            String assignmentId,
            String offerId,
            String orderId,
            String riderId,
            String status,
            String orderStatus,
            Instant assignedAt) {
    }
}
