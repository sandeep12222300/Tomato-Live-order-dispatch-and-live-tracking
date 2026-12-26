package com.tomatolive.app.tracking;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.tracking.application.port.RiderLocationRepository;
import com.tomatolive.tracking.application.port.RoutingDistanceProvider;
import com.tomatolive.tracking.application.port.TrackingEventPublisher;
import com.tomatolive.tracking.application.service.EtaCalculator;
import com.tomatolive.tracking.application.service.EtaCalculator.EtaEstimate;
import com.tomatolive.tracking.domain.model.RiderLocation;
import com.tomatolive.tracking.domain.model.TrackingEvent;
import com.tomatolive.tracking.domain.model.TrackingEventType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Builds order tracking snapshots, computes ETA without mutating order status,
 * and publishes real-time events via {@link TrackingEventPublisher}.
 */
@Service
public class OrderTrackingService {

    private final Duration staleGpsThreshold;
    private final JdbcTemplate jdbcTemplate;
    private final RiderLocationRepository locationRepository;
    private final TrackingEventPublisher eventPublisher;
    private final EtaCalculator etaCalculator;

    @Autowired
    public OrderTrackingService(
            JdbcTemplate jdbcTemplate,
            RiderLocationRepository locationRepository,
            TrackingEventPublisher eventPublisher,
            Optional<RoutingDistanceProvider> routingProvider,
            @Value("${tomatolive.tracking.silent-threshold-seconds:60}") long silentThresholdSeconds) {
        this.jdbcTemplate = jdbcTemplate;
        this.locationRepository = locationRepository;
        this.eventPublisher = eventPublisher;
        this.etaCalculator = new EtaCalculator(routingProvider.orElse(null));
        this.staleGpsThreshold = Duration.ofSeconds(silentThresholdSeconds);
    }

    public Optional<OrderTrackContext> loadOrderTrackContext(UUID orderId) {
        List<OrderTrackContext> rows = jdbcTemplate.query("""
                SELECT o.id, o.status, o.payment_status, c.user_id AS customer_user_id,
                       r.latitude AS rest_lat, r.longitude AS rest_lon,
                       o.delivery_latitude AS deliv_lat, o.delivery_longitude AS deliv_lon,
                       (SELECT a.rider_id FROM rider_assignments a
                        WHERE a.order_id = o.id AND a.status IN ('ACTIVE', 'PICKED_UP')
                        LIMIT 1) AS active_rider_id
                FROM orders o
                JOIN customers c ON c.id = o.customer_id
                JOIN restaurants r ON r.id = o.restaurant_id
                WHERE o.id = ?
                """,
                (rs, rowNum) -> new OrderTrackContext(
                        rs.getObject("id", UUID.class),
                        rs.getString("status"),
                        rs.getString("payment_status"),
                        rs.getObject("customer_user_id", UUID.class),
                        (Double) rs.getObject("rest_lat"),
                        (Double) rs.getObject("rest_lon"),
                        (Double) rs.getObject("deliv_lat"),
                        (Double) rs.getObject("deliv_lon"),
                        rs.getObject("active_rider_id", UUID.class)),
                orderId);
        return rows.stream().findFirst();
    }

    public List<TrackingEvent> buildInitialSnapshot(OrderTrackContext ctx, String lastEventId) {
        Instant now = Instant.now();
        List<TrackingEvent> events = new ArrayList<>(3);

        Map<String, Object> statusData = new LinkedHashMap<>();
        statusData.put("orderId", ctx.orderId().toString());
        statusData.put("status", ctx.status());
        statusData.put("paymentStatus", ctx.paymentStatus());
        statusData.put("reconnected", lastEventId != null && !lastEventId.isBlank());
        if (lastEventId != null && !lastEventId.isBlank()) {
            statusData.put("lastEventId", lastEventId);
        }
        events.add(new TrackingEvent(
                UUID.randomUUID().toString(), ctx.orderId().toString(),
                TrackingEventType.ORDER_STATUS, statusData, now));

        RiderLocation riderLocation = ctx.activeRiderId() == null
                ? null
                : locationRepository.findByRiderId(EntityId.of(ctx.activeRiderId())).orElse(null);

        events.add(buildLocationEvent(ctx.orderId(), ctx.activeRiderId(), riderLocation, now));
        DestinationTarget target = selectEtaDestination(
                ctx.status(), ctx.restaurantLat(), ctx.restaurantLon(), ctx.deliveryLat(), ctx.deliveryLon());
        events.add(buildEtaEvent(ctx.orderId(), riderLocation, target, now));
        return events;
    }

    public void publishOrderStatus(UUID orderId, String newStatus, Instant timestamp) {
        Map<String, Object> data = Map.of(
                "orderId", orderId.toString(),
                "status", newStatus,
                "timestamp", timestamp.toString());
        eventPublisher.publish(new TrackingEvent(
                UUID.randomUUID().toString(), orderId.toString(),
                TrackingEventType.ORDER_STATUS, data, timestamp));
    }

    public void publishRiderAssignedWithInitialEta(UUID orderId, UUID riderId, Instant timestamp) {
        publishOrderStatus(orderId, "ASSIGNED", timestamp);
        RiderLocation location = locationRepository.findByRiderId(EntityId.of(riderId)).orElse(null);
        OrderTrackContext ctx = loadOrderTrackContext(orderId).orElse(null);
        eventPublisher.publish(buildLocationEvent(orderId, riderId, location, timestamp));
        if (ctx != null) {
            DestinationTarget target = selectEtaDestination(
                    "ASSIGNED", ctx.restaurantLat(), ctx.restaurantLon(), ctx.deliveryLat(), ctx.deliveryLon());
            eventPublisher.publish(buildEtaEvent(orderId, location, target, timestamp));
        }
    }

    public void publishRiderLocationForActiveOrders(EntityId riderId, RiderLocation location) {
        List<ActiveOrderDest> orders = jdbcTemplate.query("""
                SELECT o.id, o.status, r.latitude, r.longitude, o.delivery_latitude, o.delivery_longitude
                FROM rider_assignments a
                JOIN orders o ON o.id = a.order_id
                JOIN restaurants r ON r.id = o.restaurant_id
                WHERE a.rider_id = ? AND a.status IN ('ACTIVE', 'PICKED_UP')
                """,
                (rs, rowNum) -> new ActiveOrderDest(
                        rs.getObject("id", UUID.class),
                        rs.getString("status"),
                        (Double) rs.getObject("latitude"),
                        (Double) rs.getObject("longitude"),
                        (Double) rs.getObject("delivery_latitude"),
                        (Double) rs.getObject("delivery_longitude")),
                riderId.value());

        Instant now = location.recordedAt();
        for (ActiveOrderDest order : orders) {
            eventPublisher.publish(buildLocationEvent(order.orderId(), riderId.value(), location, now));
            DestinationTarget target = selectEtaDestination(
                    order.status(), order.restLat(), order.restLon(), order.deliveryLat(), order.deliveryLon());
            eventPublisher.publish(buildEtaEvent(order.orderId(), location, target, now));
        }
    }

    private TrackingEvent buildLocationEvent(UUID orderId, UUID riderId, RiderLocation location, Instant now) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderId", orderId.toString());
        if (riderId != null) {
            data.put("riderId", riderId.toString());
        }
        if (location == null) {
            data.put("available", false);
            data.put("reason", "GPS_UNAVAILABLE");
        } else if (Duration.between(location.recordedAt(), now).compareTo(staleGpsThreshold) > 0) {
            data.put("available", false);
            data.put("reason", "GPS_STALE");
            data.put("recordedAt", location.recordedAt().toString());
        } else {
            data.put("available", true);
            data.put("latitude", location.latitude());
            data.put("longitude", location.longitude());
            data.put("recordedAt", location.recordedAt().toString());
        }
        return new TrackingEvent(
                UUID.randomUUID().toString(), orderId.toString(),
                TrackingEventType.RIDER_LOCATION, data, now);
    }

    private TrackingEvent buildEtaEvent(UUID orderId,
                                        RiderLocation location,
                                        DestinationTarget target,
                                        Instant now) {
        EtaEstimate estimate = etaCalculator.estimate(location, target.latitude(), target.longitude(), now);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("orderId", orderId.toString());
        data.put("available", estimate.available());
        data.put("target", target.targetType());
        if (estimate.available()) {
            data.put("etaMinutes", estimate.etaMinutes());
            data.put("distanceKm", estimate.distanceKm());
            data.put("method", estimate.method());
        } else {
            data.put("reason", estimate.reason());
        }
        return new TrackingEvent(
                UUID.randomUUID().toString(), orderId.toString(),
                TrackingEventType.ETA_UPDATE, data, now);
    }

    static DestinationTarget selectEtaDestination(String orderStatus,
                                                  Double restLat,
                                                  Double restLon,
                                                  Double deliveryLat,
                                                  Double deliveryLon) {
        if ("PICKED_UP".equals(orderStatus)) {
            if (deliveryLat != null && deliveryLon != null) {
                return new DestinationTarget(deliveryLat, deliveryLon, "DELIVERY_ADDRESS");
            }
            return new DestinationTarget(restLat, restLon, "RESTAURANT_FALLBACK");
        }
        return new DestinationTarget(restLat, restLon, "RESTAURANT");
    }

    /**
     * Snapshot context used when opening an SSE stream for an order.
     */
    public record OrderTrackContext(
            UUID orderId,
            String status,
            String paymentStatus,
            UUID customerUserId,
            Double restaurantLat,
            Double restaurantLon,
            Double deliveryLat,
            Double deliveryLon,
            UUID activeRiderId) {
    }

    record DestinationTarget(Double latitude, Double longitude, String targetType) {
    }

    private record ActiveOrderDest(
            UUID orderId,
            String status,
            Double restLat,
            Double restLon,
            Double deliveryLat,
            Double deliveryLon) {
    }
}
