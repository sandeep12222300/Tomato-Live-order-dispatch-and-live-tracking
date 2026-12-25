package com.tomatolive.app.support;

import com.tomatolive.support.application.port.SupportTool;
import com.tomatolive.support.application.port.SupportToolResult;
import com.tomatolive.support.domain.model.DelayCategory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Deterministic, evidence-based delay classifier strictly separate from LLM response generation.
 * Evaluates actual operational timestamps from {@code orders} and {@code order_events}.
 */
@Component
public class DelayClassificationTool implements SupportTool {

    public static final String TOOL_NAME = "delay_classification";

    static final Duration PREP_SLA = Duration.ofMinutes(20);
    static final Duration ALLOCATION_SLA = Duration.ofMinutes(10);
    static final Duration ARRIVAL_SLA = Duration.ofMinutes(15);
    static final Duration DELIVERY_SLA = Duration.ofMinutes(30);

    private final JdbcTemplate jdbcTemplate;

    public DelayClassificationTool(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public String name() {
        return TOOL_NAME;
    }

    @Override
    public String description() {
        return "Classifies order delay root cause from operational timestamps (read-only)";
    }

    @Override
    public SupportToolResult execute(UUID orderId) {
        List<OrderStateRow> orderRows = jdbcTemplate.query(
                "SELECT status, placed_at FROM orders WHERE id = ?",
                (rs, rowNum) -> new OrderStateRow(
                        rs.getString("status"),
                        toInstant(rs.getTimestamp("placed_at"))),
                orderId);
        if (orderRows.isEmpty()) {
            return new SupportToolResult(TOOL_NAME, false,
                    Map.of("category", DelayCategory.UNKNOWN.name()), "ORDER_NOT_FOUND");
        }

        OrderStateRow order = orderRows.getFirst();
        Map<String, Instant> timestamps = new LinkedHashMap<>();
        List<EventRow> events = jdbcTemplate.query(
                "SELECT to_status, occurred_at FROM order_events WHERE order_id = ? ORDER BY occurred_at ASC",
                (rs, rowNum) -> new EventRow(
                        rs.getString("to_status"),
                        toInstant(rs.getTimestamp("occurred_at"))),
                orderId);
        for (EventRow event : events) {
            if (event.occurredAt() != null) {
                timestamps.putIfAbsent(event.status(), event.occurredAt());
            }
        }
        if (order.placedAt() != null) {
            timestamps.putIfAbsent("PLACED", order.placedAt());
        }

        ClassificationResult result = classify(order.status(), timestamps, Instant.now());
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("category", result.category().name());
        facts.put("elapsedMinutes", result.elapsedMinutes());
        facts.put("thresholdMinutes", result.thresholdMinutes());
        facts.put("basis", result.basis());
        return new SupportToolResult(TOOL_NAME, true, facts, null);
    }

    public static ClassificationResult classify(String currentStatus,
                                                Map<String, Instant> timestamps,
                                                Instant now) {
        Instant placed = timestamps.get("PLACED");
        Instant accepted = timestamps.get("ACCEPTED");
        Instant ready = timestamps.get("READY");
        Instant assigned = timestamps.get("ASSIGNED");
        Instant pickedUp = timestamps.get("PICKED_UP");
        Instant delivered = timestamps.get("DELIVERED");

        if ("CANCELLED".equals(currentStatus)) {
            return new ClassificationResult(DelayCategory.NONE, 0L, 0L, "Order is cancelled");
        }

        if ("DELIVERED".equals(currentStatus) && pickedUp != null && delivered != null) {
            Duration transit = Duration.between(pickedUp, delivered);
            if (transit.compareTo(DELIVERY_SLA) > 0) {
                return new ClassificationResult(DelayCategory.DELIVERY_DELAY,
                        transit.toMinutes(), DELIVERY_SLA.toMinutes(), "PICKED_UP -> DELIVERED exceeded SLA");
            }
            return checkCompletedPhases(placed, accepted, ready, assigned, pickedUp);
        }

        if ("PICKED_UP".equals(currentStatus)) {
            if (pickedUp == null) {
                return unknown("Missing PICKED_UP timestamp");
            }
            Duration elapsed = Duration.between(pickedUp, now);
            if (elapsed.compareTo(DELIVERY_SLA) > 0) {
                return new ClassificationResult(DelayCategory.DELIVERY_DELAY,
                        elapsed.toMinutes(), DELIVERY_SLA.toMinutes(), "In transit since PICKED_UP exceeded SLA");
            }
            return new ClassificationResult(DelayCategory.NONE,
                    elapsed.toMinutes(), DELIVERY_SLA.toMinutes(), "Within delivery SLA");
        }

        if ("ASSIGNED".equals(currentStatus)) {
            if (assigned == null) {
                return unknown("Missing ASSIGNED timestamp");
            }
            Duration elapsed = Duration.between(assigned, now);
            if (elapsed.compareTo(ARRIVAL_SLA) > 0) {
                return new ClassificationResult(DelayCategory.RIDER_ARRIVAL_DELAY,
                        elapsed.toMinutes(), ARRIVAL_SLA.toMinutes(), "Waiting for pickup since ASSIGNED");
            }
            return new ClassificationResult(DelayCategory.NONE,
                    elapsed.toMinutes(), ARRIVAL_SLA.toMinutes(), "Within rider arrival SLA");
        }

        if ("READY".equals(currentStatus)) {
            if (ready == null) {
                return unknown("Missing READY timestamp");
            }
            Duration elapsed = Duration.between(ready, now);
            if (elapsed.compareTo(ALLOCATION_SLA) > 0) {
                return new ClassificationResult(DelayCategory.RIDER_ALLOCATION_DELAY,
                        elapsed.toMinutes(), ALLOCATION_SLA.toMinutes(), "Waiting for rider assignment since READY");
            }
            return new ClassificationResult(DelayCategory.NONE,
                    elapsed.toMinutes(), ALLOCATION_SLA.toMinutes(), "Within rider allocation SLA");
        }

        if ("PLACED".equals(currentStatus) || "ACCEPTED".equals(currentStatus)) {
            Instant start = accepted != null ? accepted : placed;
            if (start == null) {
                return unknown("Missing PLACED/ACCEPTED timestamp");
            }
            Duration elapsed = Duration.between(start, now);
            if (elapsed.compareTo(PREP_SLA) > 0) {
                return new ClassificationResult(DelayCategory.RESTAURANT_PREPARATION_DELAY,
                        elapsed.toMinutes(), PREP_SLA.toMinutes(), "Restaurant preparation exceeded SLA");
            }
            return new ClassificationResult(DelayCategory.NONE,
                    elapsed.toMinutes(), PREP_SLA.toMinutes(), "Within restaurant preparation SLA");
        }

        return unknown("Insufficient operational timestamp evidence");
    }

    private static ClassificationResult checkCompletedPhases(Instant placed,
                                                             Instant accepted,
                                                             Instant ready,
                                                             Instant assigned,
                                                             Instant pickedUp) {
        if (assigned != null && pickedUp != null && Duration.between(assigned, pickedUp).compareTo(ARRIVAL_SLA) > 0) {
            return new ClassificationResult(DelayCategory.RIDER_ARRIVAL_DELAY,
                    Duration.between(assigned, pickedUp).toMinutes(), ARRIVAL_SLA.toMinutes(),
                    "ASSIGNED -> PICKED_UP exceeded SLA");
        }
        if (ready != null && assigned != null && Duration.between(ready, assigned).compareTo(ALLOCATION_SLA) > 0) {
            return new ClassificationResult(DelayCategory.RIDER_ALLOCATION_DELAY,
                    Duration.between(ready, assigned).toMinutes(), ALLOCATION_SLA.toMinutes(),
                    "READY -> ASSIGNED exceeded SLA");
        }
        Instant prepStart = accepted != null ? accepted : placed;
        if (prepStart != null && ready != null && Duration.between(prepStart, ready).compareTo(PREP_SLA) > 0) {
            return new ClassificationResult(DelayCategory.RESTAURANT_PREPARATION_DELAY,
                    Duration.between(prepStart, ready).toMinutes(), PREP_SLA.toMinutes(),
                    "Preparation exceeded SLA");
        }
        return new ClassificationResult(DelayCategory.NONE, 0L, 0L, "Order delivered within SLA");
    }

    private static ClassificationResult unknown(String basis) {
        return new ClassificationResult(DelayCategory.UNKNOWN, 0L, 0L, basis);
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    public record ClassificationResult(
            DelayCategory category,
            long elapsedMinutes,
            long thresholdMinutes,
            String basis) {
    }

    private record OrderStateRow(String status, Instant placedAt) {
    }

    private record EventRow(String status, Instant occurredAt) {
    }
}
