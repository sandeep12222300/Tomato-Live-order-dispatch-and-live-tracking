package com.tomatolive.app.dispatch;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.dispatch.application.port.DispatchOfferRepository;
import com.tomatolive.dispatch.application.port.RiderAssignmentRepository;
import com.tomatolive.dispatch.application.port.RiderSelectionStrategy;
import com.tomatolive.dispatch.application.port.RiderSelectionStrategy.RiderCandidate;
import com.tomatolive.dispatch.domain.model.DispatchOffer;
import com.tomatolive.dispatch.domain.model.OfferStatus;
import com.tomatolive.tracking.application.port.NearbyRiderFinder;
import com.tomatolive.tracking.application.port.NearbyRiderFinder.NearbyRider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Coordinates asynchronous rider selection, offer creation (30s expiry),
 * offer expiration sweeps, and next-candidate redispatch.
 * Never holds database locks while querying Redis GEO.
 */
@Service
public class DispatchEngineService {

    private static final Logger LOG = LoggerFactory.getLogger(DispatchEngineService.class);

    private final JdbcTemplate jdbcTemplate;
    private final NearbyRiderFinder nearbyRiderFinder;
    private final RiderSelectionStrategy selectionStrategy;
    private final DispatchOfferRepository offerRepository;
    private final RiderAssignmentRepository assignmentRepository;
    private final DispatchMetrics metrics;
    private final TransactionTemplate transactionTemplate;
    private final double searchRadiusKm;
    private final int maxCandidates;
    private final long offerTtlSeconds;

    public DispatchEngineService(
            JdbcTemplate jdbcTemplate,
            NearbyRiderFinder nearbyRiderFinder,
            RiderSelectionStrategy selectionStrategy,
            DispatchOfferRepository offerRepository,
            RiderAssignmentRepository assignmentRepository,
            DispatchMetrics metrics,
            TransactionTemplate transactionTemplate,
            @Value("${tomatolive.dispatch.search-radius-km:10.0}") double searchRadiusKm,
            @Value("${tomatolive.dispatch.max-candidates:50}") int maxCandidates,
            @Value("${tomatolive.dispatch.offer-ttl-seconds:30}") long offerTtlSeconds) {
        this.jdbcTemplate = jdbcTemplate;
        this.nearbyRiderFinder = nearbyRiderFinder;
        this.selectionStrategy = selectionStrategy;
        this.offerRepository = offerRepository;
        this.assignmentRepository = assignmentRepository;
        this.metrics = metrics;
        this.transactionTemplate = transactionTemplate;
        this.searchRadiusKm = searchRadiusKm;
        this.maxCandidates = maxCandidates;
        this.offerTtlSeconds = offerTtlSeconds;
    }

    public Optional<DispatchOffer> dispatchOrder(EntityId orderId) {
        OrderDispatchContext ctx = loadOrderContext(orderId.value()).orElse(null);
        if (ctx == null || !"READY".equals(ctx.status())) {
            return Optional.empty();
        }
        if (assignmentRepository.findActiveByOrderId(orderId).isPresent()
                || offerRepository.hasPendingOfferForOrder(orderId)) {
            return Optional.empty();
        }
        if (ctx.latitude() == null || ctx.longitude() == null) {
            LOG.warn("Restaurant {} has no coordinates configured; skipping geo dispatch for order {}",
                    ctx.restaurantId(), orderId);
            return Optional.empty();
        }

        // External Redis GEO call happens strictly OUTSIDE any database transaction/lock
        List<NearbyRider> nearby = nearbyRiderFinder.findNearby(
                ctx.latitude(), ctx.longitude(), searchRadiusKm, maxCandidates);
        if (nearby.isEmpty()) {
            return Optional.empty();
        }

        List<RiderCandidate> candidates = loadCandidateStates(nearby);
        Set<EntityId> excluded = offerRepository.findOfferedRiderIdsForOrder(orderId);
        Optional<RiderCandidate> chosen = selectionStrategy.selectNext(candidates, excluded);
        if (chosen.isEmpty()) {
            return Optional.empty();
        }

        return createOfferSafely(orderId, chosen.get().riderId());
    }

    public List<EntityId> expirePendingOffers() {
        List<EntityId> affected = transactionTemplate.execute(status -> {
            Instant dbNow = fetchDatabaseNow();
            List<DispatchOffer> expiredOffers = offerRepository.findPendingExpiredForUpdate(dbNow);
            if (expiredOffers.isEmpty()) {
                return List.of();
            }
            List<EntityId> affectedOrders = new ArrayList<>(expiredOffers.size());
            for (DispatchOffer offer : expiredOffers) {
                DispatchOffer expired = new DispatchOffer(
                        offer.getId(),
                        offer.getOrderId(),
                        offer.getRiderId(),
                        OfferStatus.EXPIRED,
                        offer.getOfferedAt(),
                        offer.getExpiresAt(),
                        dbNow,
                        offer.getCreatedAt(),
                        dbNow);
                offerRepository.save(expired);
                affectedOrders.add(offer.getOrderId());
            }
            metrics.offerExpired(expiredOffers.size());
            return affectedOrders.stream().distinct().toList();
        });
        return affected == null ? List.of() : affected;
    }

    public void expireAndRedispatch() {
        // Expiration transaction commits BEFORE Redis GEO calls for next candidates
        List<EntityId> affectedOrders = expirePendingOffers();
        for (EntityId orderId : affectedOrders) {
            metrics.redispatchRetried();
            dispatchOrder(orderId);
        }
    }

    /**
     * Retries READY orders that currently have no active assignment and no pending offer,
     * ensuring orders are never permanently dropped when all riders were temporarily busy or offline.
     */
    public int redispatchUnassignedReadyOrders(int batchSize) {
        List<UUID> waitingOrders = jdbcTemplate.query("""
                SELECT o.id
                FROM orders o
                WHERE o.status = 'READY'
                  AND NOT EXISTS (
                      SELECT 1 FROM rider_assignments a
                      WHERE a.order_id = o.id AND a.status IN ('ACTIVE', 'PICKED_UP'))
                  AND NOT EXISTS (
                      SELECT 1 FROM dispatch_offers d
                      WHERE d.order_id = o.id AND d.status = 'PENDING')
                ORDER BY o.updated_at ASC
                LIMIT ?
                """,
                (rs, rowNum) -> rs.getObject("id", UUID.class),
                batchSize);

        int offered = 0;
        for (UUID orderId : waitingOrders) {
            metrics.redispatchRetried();
            if (dispatchOrder(EntityId.of(orderId)).isPresent()) {
                offered++;
            }
        }
        return offered;
    }

    private Optional<DispatchOffer> createOfferSafely(EntityId orderId, EntityId riderId) {
        try {
            DispatchOffer saved = transactionTemplate.execute(status -> {
                Instant dbNow = fetchDatabaseNow();
                DispatchOffer offer = new DispatchOffer(
                        EntityId.generate(),
                        orderId,
                        riderId,
                        OfferStatus.PENDING,
                        dbNow,
                        dbNow.plusSeconds(offerTtlSeconds),
                        null,
                        dbNow,
                        dbNow);
                return offerRepository.save(offer);
            });
            if (saved == null) {
                return Optional.empty();
            }
            metrics.offerCreated();
            return Optional.of(saved);
        } catch (DataIntegrityViolationException ex) {
            // Duplicate (order_id, rider_id) offer prevented by database constraint
            return Optional.empty();
        }
    }

    private Optional<OrderDispatchContext> loadOrderContext(UUID orderId) {
        List<OrderDispatchContext> rows = jdbcTemplate.query("""
                SELECT o.status, o.restaurant_id, r.latitude, r.longitude
                FROM orders o
                JOIN restaurants r ON r.id = o.restaurant_id
                WHERE o.id = ?
                """,
                (rs, rowNum) -> new OrderDispatchContext(
                        rs.getString("status"),
                        rs.getObject("restaurant_id", UUID.class),
                        (Double) rs.getObject("latitude"),
                        (Double) rs.getObject("longitude")),
                orderId);
        return rows.stream().findFirst();
    }

    private List<RiderCandidate> loadCandidateStates(List<NearbyRider> nearby) {
        List<RiderCandidate> candidates = new ArrayList<>(nearby.size());
        for (NearbyRider nr : nearby) {
            List<RiderRow> rows = jdbcTemplate.query("""
                    SELECT r.status, r.max_capacity,
                           (SELECT COUNT(*) FROM rider_assignments a
                            WHERE a.rider_id = r.id AND a.status IN ('ACTIVE', 'PICKED_UP')) AS active_count
                    FROM riders r
                    WHERE r.id = ?
                    """,
                    (rs, rowNum) -> new RiderRow(
                            rs.getString("status"),
                            rs.getInt("max_capacity"),
                            rs.getInt("active_count")),
                    nr.riderId().value());
            if (!rows.isEmpty()) {
                RiderRow row = rows.getFirst();
                boolean online = !"OFFLINE".equals(row.status());
                candidates.add(new RiderCandidate(
                        nr.riderId(), nr.distanceKm(), online, row.maxCapacity(), row.activeCount()));
            }
        }
        return candidates;
    }

    private Instant fetchDatabaseNow() {
        Timestamp ts = jdbcTemplate.queryForObject("SELECT CURRENT_TIMESTAMP", Timestamp.class);
        return ts == null ? Instant.now() : ts.toInstant();
    }

    private record OrderDispatchContext(String status, UUID restaurantId, Double latitude, Double longitude) {
    }

    private record RiderRow(String status, int maxCapacity, int activeCount) {
    }
}
