package com.tomatolive.app.dispatch;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.order.application.port.OrderAssignmentSyncPort;
import com.tomatolive.order.domain.model.OrderStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Synchronizes {@code rider_assignments}, {@code riders.active_order_count}, {@code riders.status},
 * and pending {@code dispatch_offers} whenever an order moves to PICKED_UP, DELIVERED, or CANCELLED.
 *
 * <p>Always executes inside the caller's transaction where the {@code orders} row is already locked,
 * preserving the strict lock acquisition order: {@code orders} -> {@code riders} -> {@code dispatch_offers}.
 */
@Component
public class OrderAssignmentSyncJdbcAdapter implements OrderAssignmentSyncPort {

    private final JdbcTemplate jdbcTemplate;

    public OrderAssignmentSyncJdbcAdapter(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void onOrderStatusChanged(EntityId orderId, OrderStatus newStatus, Instant occurredAt) {
        Timestamp ts = Timestamp.from(occurredAt);
        UUID id = orderId.value();

        switch (newStatus) {
            case PICKED_UP -> jdbcTemplate.update("""
                    UPDATE rider_assignments
                    SET status = 'PICKED_UP', picked_up_at = COALESCE(picked_up_at, ?), updated_at = ?
                    WHERE order_id = ? AND status = 'ACTIVE'
                    """, ts, ts, id);
            case DELIVERED -> completeAndReleaseRider(id, "COMPLETED", ts);
            case CANCELLED -> {
                jdbcTemplate.update("""
                        UPDATE dispatch_offers
                        SET status = 'CANCELLED', responded_at = COALESCE(responded_at, ?), updated_at = ?
                        WHERE order_id = ? AND status = 'PENDING'
                        """, ts, ts, id);
                completeAndReleaseRider(id, "CANCELLED", ts);
            }
            default -> {
            }
        }
    }

    private void completeAndReleaseRider(UUID orderId, String terminalAssignmentStatus, Timestamp ts) {
        List<UUID> riderIds = jdbcTemplate.query("""
                SELECT rider_id
                FROM rider_assignments
                WHERE order_id = ? AND status IN ('ACTIVE', 'PICKED_UP')
                """,
                (rs, rowNum) -> rs.getObject("rider_id", UUID.class),
                orderId);
        if (riderIds.isEmpty()) {
            return;
        }
        UUID riderId = riderIds.getFirst();

        // Lock rider row after order row (matches OfferAcceptanceService lock order)
        List<RiderCapRow> riderRows = jdbcTemplate.query("""
                SELECT status, max_capacity
                FROM riders
                WHERE id = ?
                FOR UPDATE
                """,
                (rs, rowNum) -> new RiderCapRow(rs.getString("status"), rs.getInt("max_capacity")),
                riderId);

        jdbcTemplate.update("""
                UPDATE rider_assignments
                SET status = ?, completed_at = COALESCE(completed_at, ?), updated_at = ?
                WHERE order_id = ? AND status IN ('ACTIVE', 'PICKED_UP')
                """, terminalAssignmentStatus, ts, ts, orderId);

        if (riderRows.isEmpty()) {
            return;
        }
        RiderCapRow rider = riderRows.getFirst();
        Integer remainingActive = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM rider_assignments
                WHERE rider_id = ? AND status IN ('ACTIVE', 'PICKED_UP')
                """, Integer.class, riderId);
        int activeCount = remainingActive == null ? 0 : remainingActive;
        String nextStatus = "ON_DELIVERY".equals(rider.status()) && activeCount < rider.maxCapacity()
                ? "AVAILABLE"
                : rider.status();

        jdbcTemplate.update("""
                UPDATE riders
                SET active_order_count = ?, status = ?, updated_at = ?
                WHERE id = ?
                """, activeCount, nextStatus, ts, riderId);
    }

    private record RiderCapRow(String status, int maxCapacity) {
    }
}
