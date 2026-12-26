package com.tomatolive.app.support;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.support.application.port.SupportTool;
import com.tomatolive.support.application.port.SupportToolResult;
import com.tomatolive.tracking.application.port.RiderLocationRepository;
import com.tomatolive.tracking.application.port.RoutingDistanceProvider;
import com.tomatolive.tracking.application.service.EtaCalculator;
import com.tomatolive.tracking.application.service.EtaCalculator.EtaEstimate;
import com.tomatolive.tracking.domain.model.RiderLocation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-only tool estimating delivery ETA from live tracking data without modifying order status.
 */
@Component
public class EtaLookupTool implements SupportTool {

    public static final String TOOL_NAME = "eta_lookup";

    private final JdbcTemplate jdbcTemplate;
    private final RiderLocationRepository locationRepository;
    private final EtaCalculator etaCalculator;

    @Autowired
    public EtaLookupTool(JdbcTemplate jdbcTemplate,
                         RiderLocationRepository locationRepository,
                         Optional<RoutingDistanceProvider> routingProvider) {
        this.jdbcTemplate = jdbcTemplate;
        this.locationRepository = locationRepository;
        this.etaCalculator = new EtaCalculator(routingProvider.orElse(null));
    }

    @Override
    public String name() {
        return TOOL_NAME;
    }

    @Override
    public String description() {
        return "Estimates delivery ETA from active rider GPS and restaurant coordinates without mutating orders";
    }

    @Override
    public SupportToolResult execute(UUID orderId) {
        List<DestRow> rows = jdbcTemplate.query("""
                SELECT o.status, r.latitude AS rest_lat, r.longitude AS rest_lon,
                       o.delivery_latitude AS deliv_lat, o.delivery_longitude AS deliv_lon,
                       (SELECT a.rider_id FROM rider_assignments a
                        WHERE a.order_id = o.id AND a.status IN ('ACTIVE', 'PICKED_UP')
                        LIMIT 1) AS active_rider_id
                FROM orders o
                JOIN restaurants r ON r.id = o.restaurant_id
                WHERE o.id = ?
                """,
                (rs, rowNum) -> new DestRow(
                        rs.getString("status"),
                        (Double) rs.getObject("rest_lat"),
                        (Double) rs.getObject("rest_lon"),
                        (Double) rs.getObject("deliv_lat"),
                        (Double) rs.getObject("deliv_lon"),
                        rs.getObject("active_rider_id", UUID.class)),
                orderId);

        if (rows.isEmpty()) {
            return new SupportToolResult(TOOL_NAME, false, Map.of(), "ORDER_NOT_FOUND");
        }
        DestRow row = rows.getFirst();
        if (row.activeRiderId() == null) {
            return new SupportToolResult(TOOL_NAME, false, Map.of(), "NO_ACTIVE_RIDER");
        }

        RiderLocation loc = locationRepository.findByRiderId(EntityId.of(row.activeRiderId())).orElse(null);
        boolean headingToCustomer = "PICKED_UP".equals(row.status());
        boolean hasDeliveryCoords = row.delivLat() != null && row.delivLon() != null;
        Double targetLat = headingToCustomer && hasDeliveryCoords ? row.delivLat() : row.restLat();
        Double targetLon = headingToCustomer && hasDeliveryCoords ? row.delivLon() : row.restLon();
        String targetType = headingToCustomer
                ? (hasDeliveryCoords ? "DELIVERY_ADDRESS" : "RESTAURANT_FALLBACK")
                : "RESTAURANT";

        EtaEstimate estimate = etaCalculator.estimate(loc, targetLat, targetLon, Instant.now());
        if (!estimate.available()) {
            return new SupportToolResult(TOOL_NAME, false, Map.of("target", targetType), estimate.reason());
        }

        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("etaMinutes", estimate.etaMinutes());
        facts.put("distanceKm", estimate.distanceKm());
        facts.put("method", estimate.method());
        facts.put("target", targetType);
        return new SupportToolResult(TOOL_NAME, true, facts, null);
    }

    private record DestRow(
            String status,
            Double restLat,
            Double restLon,
            Double delivLat,
            Double delivLon,
            UUID activeRiderId) {
    }
}
