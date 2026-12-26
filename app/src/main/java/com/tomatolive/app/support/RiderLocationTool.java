package com.tomatolive.app.support;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.support.application.port.SupportTool;
import com.tomatolive.support.application.port.SupportToolResult;
import com.tomatolive.tracking.application.port.RiderLocationRepository;
import com.tomatolive.tracking.domain.model.RiderLocation;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-only tool retrieving the assigned rider's latest GPS snapshot from Redis GEO.
 * Never fabricates coordinates when a rider is unassigned, missing, or silent for >60s.
 */
@Component
public class RiderLocationTool implements SupportTool {

    public static final String TOOL_NAME = "rider_location";

    private final Duration staleThreshold;
    private final JdbcTemplate jdbcTemplate;
    private final RiderLocationRepository locationRepository;

    public RiderLocationTool(
            JdbcTemplate jdbcTemplate,
            RiderLocationRepository locationRepository,
            @Value("${tomatolive.tracking.silent-threshold-seconds:60}") long silentThresholdSeconds) {
        this.jdbcTemplate = jdbcTemplate;
        this.locationRepository = locationRepository;
        this.staleThreshold = Duration.ofSeconds(silentThresholdSeconds);
    }

    @Override
    public String name() {
        return TOOL_NAME;
    }

    @Override
    public String description() {
        return "Reads latest rider GPS coordinates and freshness from Redis for an assigned order";
    }

    @Override
    public SupportToolResult execute(UUID orderId) {
        List<UUID> riderIds = jdbcTemplate.query("""
                SELECT rider_id
                FROM rider_assignments
                WHERE order_id = ? AND status IN ('ACTIVE', 'PICKED_UP')
                LIMIT 1
                """,
                (rs, rowNum) -> rs.getObject("rider_id", UUID.class),
                orderId);

        if (riderIds.isEmpty()) {
            return new SupportToolResult(TOOL_NAME, false, Map.of("assigned", false), "NO_ACTIVE_RIDER");
        }

        UUID riderId = riderIds.getFirst();
        Optional<RiderLocation> locationOpt = locationRepository.findByRiderId(EntityId.of(riderId));
        if (locationOpt.isEmpty()) {
            return new SupportToolResult(TOOL_NAME, false,
                    Map.of("assigned", true, "riderId", riderId.toString()), "GPS_UNAVAILABLE");
        }

        RiderLocation loc = locationOpt.get();
        Instant now = Instant.now();
        if (Duration.between(loc.recordedAt(), now).compareTo(staleThreshold) > 0) {
            return new SupportToolResult(TOOL_NAME, false,
                    Map.of("assigned", true, "riderId", riderId.toString(),
                            "recordedAt", loc.recordedAt().toString()),
                    "GPS_STALE");
        }

        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("assigned", true);
        facts.put("riderId", riderId.toString());
        facts.put("latitude", loc.latitude());
        facts.put("longitude", loc.longitude());
        facts.put("recordedAt", loc.recordedAt().toString());
        return new SupportToolResult(TOOL_NAME, true, facts, null);
    }
}
