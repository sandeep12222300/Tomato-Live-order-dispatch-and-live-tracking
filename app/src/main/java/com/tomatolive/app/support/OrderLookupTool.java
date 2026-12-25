package com.tomatolive.app.support;

import com.tomatolive.support.application.port.SupportTool;
import com.tomatolive.support.application.port.SupportToolResult;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Read-only tool retrieving order status, restaurant metadata, and operational timestamps from PostgreSQL.
 */
@Component
public class OrderLookupTool implements SupportTool {

    public static final String TOOL_NAME = "order_lookup";

    private final JdbcTemplate jdbcTemplate;

    public OrderLookupTool(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public String name() {
        return TOOL_NAME;
    }

    @Override
    public String description() {
        return "Reads authoritative order status, payment status, and operational timestamps from PostgreSQL";
    }

    @Override
    public SupportToolResult execute(UUID orderId) {
        List<OrderRow> rows = jdbcTemplate.query("""
                SELECT o.id, o.status, o.payment_status, o.total_amount, o.currency,
                       o.placed_at, o.paid_at, o.updated_at, r.name AS restaurant_name,
                       (SELECT a.rider_id FROM rider_assignments a
                        WHERE a.order_id = o.id AND a.status IN ('ACTIVE', 'PICKED_UP')
                        LIMIT 1) AS active_rider_id
                FROM orders o
                JOIN restaurants r ON r.id = o.restaurant_id
                WHERE o.id = ?
                """,
                (rs, rowNum) -> new OrderRow(
                        rs.getObject("id", UUID.class),
                        rs.getString("status"),
                        rs.getString("payment_status"),
                        rs.getBigDecimal("total_amount").toPlainString(),
                        rs.getString("currency"),
                        toInstant(rs.getTimestamp("placed_at")),
                        toInstant(rs.getTimestamp("paid_at")),
                        toInstant(rs.getTimestamp("updated_at")),
                        rs.getString("restaurant_name"),
                        rs.getObject("active_rider_id", UUID.class)),
                orderId);

        if (rows.isEmpty()) {
            return new SupportToolResult(TOOL_NAME, false, Map.of(), "ORDER_NOT_FOUND");
        }
        OrderRow row = rows.getFirst();

        Map<String, String> timestamps = new LinkedHashMap<>();
        List<EventTime> events = jdbcTemplate.query("""
                SELECT to_status, occurred_at
                FROM order_events
                WHERE order_id = ?
                ORDER BY occurred_at ASC
                """,
                (rs, rowNum) -> new EventTime(rs.getString("to_status"), toInstant(rs.getTimestamp("occurred_at"))),
                orderId);
        for (EventTime e : events) {
            if (e.occurredAt() != null) {
                timestamps.putIfAbsent(e.status(), e.occurredAt().toString());
            }
        }

        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("orderId", row.id().toString());
        facts.put("status", row.status());
        facts.put("paymentStatus", row.paymentStatus());
        facts.put("totalAmount", row.totalAmount());
        facts.put("currency", row.currency());
        facts.put("restaurantName", row.restaurantName());
        if (row.placedAt() != null) {
            facts.put("placedAt", row.placedAt().toString());
        }
        if (row.paidAt() != null) {
            facts.put("paidAt", row.paidAt().toString());
        }
        if (row.updatedAt() != null) {
            facts.put("updatedAt", row.updatedAt().toString());
        }
        if (row.activeRiderId() != null) {
            facts.put("activeRiderId", row.activeRiderId().toString());
        }
        facts.put("statusTimestamps", timestamps);
        return new SupportToolResult(TOOL_NAME, true, facts, null);
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private record OrderRow(
            UUID id,
            String status,
            String paymentStatus,
            String totalAmount,
            String currency,
            Instant placedAt,
            Instant paidAt,
            Instant updatedAt,
            String restaurantName,
            UUID activeRiderId) {
    }

    private record EventTime(String status, Instant occurredAt) {
    }
}
