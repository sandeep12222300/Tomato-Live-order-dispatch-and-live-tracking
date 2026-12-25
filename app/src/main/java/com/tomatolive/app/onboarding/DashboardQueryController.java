package com.tomatolive.app.onboarding;

import com.tomatolive.auth.domain.model.AuthenticatedUser;
import com.tomatolive.auth.domain.model.Role;
import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.ResourceNotFoundException;
import com.tomatolive.common.domain.exception.UnauthorizedException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Role-scoped read endpoints enabling dashboards to load profiles, restaurants,
 * orders, and rider assignments directly from PostgreSQL without mock data.
 * Identity is derived strictly from the verified JWT SecurityContext.
 */
@RestController
@Tag(name = "Queries", description = "Authenticated profile, restaurant, order, and assignment queries")
public class DashboardQueryController {

    private final JdbcTemplate jdbcTemplate;

    public DashboardQueryController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/api/customers/me")
    @Operation(summary = "Return the authenticated customer's profile")
    public ResponseEntity<CustomerMeResponse> myCustomerProfile() {
        AuthenticatedUser caller = requireRole(Role.CUSTOMER);
        List<CustomerMeResponse> rows = jdbcTemplate.query("""
                SELECT id, user_id, full_name, phone_number, default_delivery_address
                FROM customers
                WHERE user_id = ?
                """,
                (rs, rowNum) -> new CustomerMeResponse(
                        rs.getObject("id", UUID.class).toString(),
                        rs.getObject("user_id", UUID.class).toString(),
                        rs.getString("full_name"),
                        rs.getString("phone_number"),
                        rs.getString("default_delivery_address")),
                caller.userId().value());
        if (rows.isEmpty()) {
            throw new ResourceNotFoundException("Customer profile", caller.userId().toString());
        }
        return ResponseEntity.ok(rows.getFirst());
    }

    @GetMapping("/api/restaurants/me")
    @Operation(summary = "Return the authenticated restaurant owner's primary restaurant profile")
    public ResponseEntity<RestaurantSummary> myRestaurantProfile() {
        AuthenticatedUser caller = requireRole(Role.RESTAURANT);
        List<RestaurantSummary> rows = jdbcTemplate.query("""
                SELECT id, owner_user_id, name, address, phone_number, is_open, latitude, longitude
                FROM restaurants
                WHERE owner_user_id = ?
                ORDER BY created_at DESC
                LIMIT 1
                """,
                DashboardQueryController::mapRestaurant,
                caller.userId().value());
        if (rows.isEmpty()) {
            throw new ResourceNotFoundException("Restaurant profile", caller.userId().toString());
        }
        return ResponseEntity.ok(rows.getFirst());
    }

    @GetMapping("/api/riders/me")
    @Operation(summary = "Return the authenticated rider's profile, status, and capacity")
    public ResponseEntity<RiderMeResponse> myRiderProfile() {
        AuthenticatedUser caller = requireRole(Role.RIDER);
        List<RiderMeResponse> rows = jdbcTemplate.query("""
                SELECT id, user_id, full_name, phone_number, status, max_capacity, active_order_count
                FROM riders
                WHERE user_id = ?
                """,
                (rs, rowNum) -> new RiderMeResponse(
                        rs.getObject("id", UUID.class).toString(),
                        rs.getObject("user_id", UUID.class).toString(),
                        rs.getString("full_name"),
                        rs.getString("phone_number"),
                        rs.getString("status"),
                        rs.getInt("max_capacity"),
                        rs.getInt("active_order_count")),
                caller.userId().value());
        if (rows.isEmpty()) {
            throw new ResourceNotFoundException("Rider profile", caller.userId().toString());
        }
        return ResponseEntity.ok(rows.getFirst());
    }

    @GetMapping("/api/restaurants")
    @Operation(summary = "List open restaurants for ordering")
    public ResponseEntity<List<RestaurantSummary>> listOpenRestaurants() {
        requireCaller();
        List<RestaurantSummary> rows = jdbcTemplate.query("""
                SELECT id, owner_user_id, name, address, phone_number, is_open, latitude, longitude
                FROM restaurants
                WHERE is_open = TRUE
                ORDER BY created_at DESC
                LIMIT 100
                """,
                DashboardQueryController::mapRestaurant);
        return ResponseEntity.ok(rows);
    }

    @GetMapping("/api/orders")
    @Operation(summary = "List orders scoped to the authenticated caller's role and ownership")
    public ResponseEntity<List<OrderListItem>> listMyOrders() {
        AuthenticatedUser caller = requireCaller();
        String baseSelect = """
                SELECT o.id, o.customer_id, o.restaurant_id, r.name AS restaurant_name,
                       o.status, o.payment_status, o.delivery_address, o.currency,
                       o.total_amount, o.placed_at, o.updated_at,
                       (SELECT a.rider_id FROM rider_assignments a
                        WHERE a.order_id = o.id AND a.status IN ('ACTIVE', 'PICKED_UP')
                        LIMIT 1) AS active_rider_id,
                       (SELECT rd.full_name FROM rider_assignments a
                        JOIN riders rd ON rd.id = a.rider_id
                        WHERE a.order_id = o.id AND a.status IN ('ACTIVE', 'PICKED_UP')
                        LIMIT 1) AS active_rider_name
                FROM orders o
                JOIN restaurants r ON r.id = o.restaurant_id
                """;
        List<OrderListItem> rows = switch (caller.role()) {
            case CUSTOMER -> jdbcTemplate.query(
                    baseSelect + "JOIN customers c ON c.id = o.customer_id "
                            + "WHERE c.user_id = ? ORDER BY o.placed_at DESC LIMIT 100",
                    DashboardQueryController::mapOrderListItem,
                    caller.userId().value());
            case RESTAURANT -> jdbcTemplate.query(
                    baseSelect + "WHERE r.owner_user_id = ? ORDER BY o.placed_at DESC LIMIT 100",
                    DashboardQueryController::mapOrderListItem,
                    caller.userId().value());
            case RIDER -> jdbcTemplate.query(
                    baseSelect + "JOIN rider_assignments ra ON ra.order_id = o.id "
                            + "JOIN riders rdr ON rdr.id = ra.rider_id "
                            + "WHERE rdr.user_id = ? ORDER BY o.placed_at DESC LIMIT 100",
                    DashboardQueryController::mapOrderListItem,
                    caller.userId().value());
            case ADMIN -> jdbcTemplate.query(
                    baseSelect + "ORDER BY o.placed_at DESC LIMIT 100",
                    DashboardQueryController::mapOrderListItem);
        };
        return ResponseEntity.ok(rows);
    }

    @GetMapping("/api/riders/{id}/assignments")
    @Operation(summary = "List active and recent delivery assignments for the authenticated rider")
    public ResponseEntity<List<RiderAssignmentSummary>> listRiderAssignments(@PathVariable UUID id) {
        AuthenticatedUser caller = requireCaller();
        if (caller.role() != Role.ADMIN) {
            if (caller.role() != Role.RIDER) {
                throw new AccessDeniedException("Rider role required");
            }
            List<UUID> owners = jdbcTemplate.query(
                    "SELECT user_id FROM riders WHERE id = ?",
                    (rs, rowNum) -> rs.getObject("user_id", UUID.class),
                    id);
            if (owners.isEmpty() || !caller.userId().value().equals(owners.getFirst())) {
                throw new AccessDeniedException("Rider identity does not match authenticated token");
            }
        }
        List<RiderAssignmentSummary> rows = jdbcTemplate.query("""
                SELECT a.id AS assignment_id, a.offer_id, a.order_id, a.status AS assignment_status,
                       o.status AS order_status, o.delivery_address, o.total_amount, o.currency,
                       r.name AS restaurant_name, a.assigned_at, a.picked_up_at, a.completed_at
                FROM rider_assignments a
                JOIN orders o ON o.id = a.order_id
                JOIN restaurants r ON r.id = o.restaurant_id
                WHERE a.rider_id = ?
                ORDER BY a.assigned_at DESC
                LIMIT 50
                """,
                (rs, rowNum) -> new RiderAssignmentSummary(
                        rs.getObject("assignment_id", UUID.class).toString(),
                        nullableUuid(rs.getObject("offer_id", UUID.class)),
                        rs.getObject("order_id", UUID.class).toString(),
                        rs.getString("assignment_status"),
                        rs.getString("order_status"),
                        rs.getString("delivery_address"),
                        rs.getBigDecimal("total_amount"),
                        rs.getString("currency"),
                        rs.getString("restaurant_name"),
                        toInstant(rs.getTimestamp("assigned_at")),
                        toInstant(rs.getTimestamp("picked_up_at")),
                        toInstant(rs.getTimestamp("completed_at"))),
                id);
        return ResponseEntity.ok(rows);
    }

    private static RestaurantSummary mapRestaurant(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new RestaurantSummary(
                rs.getObject("id", UUID.class).toString(),
                rs.getObject("owner_user_id", UUID.class).toString(),
                rs.getString("name"),
                rs.getString("address"),
                rs.getString("phone_number"),
                rs.getBoolean("is_open"),
                (Double) rs.getObject("latitude"),
                (Double) rs.getObject("longitude"));
    }

    private static OrderListItem mapOrderListItem(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new OrderListItem(
                rs.getObject("id", UUID.class).toString(),
                rs.getObject("customer_id", UUID.class).toString(),
                rs.getObject("restaurant_id", UUID.class).toString(),
                rs.getString("restaurant_name"),
                rs.getString("status"),
                rs.getString("payment_status"),
                rs.getString("delivery_address"),
                rs.getString("currency"),
                rs.getBigDecimal("total_amount"),
                toInstant(rs.getTimestamp("placed_at")),
                toInstant(rs.getTimestamp("updated_at")),
                nullableUuid(rs.getObject("active_rider_id", UUID.class)),
                rs.getString("active_rider_name"));
    }

    private static String nullableUuid(UUID id) {
        return id == null ? null : id.toString();
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }

    private static AuthenticatedUser requireRole(Role required) {
        AuthenticatedUser caller = requireCaller();
        if (caller.role() != required) {
            throw new AccessDeniedException("Role " + required + " required");
        }
        return caller;
    }

    private static AuthenticatedUser requireCaller() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) {
            throw new UnauthorizedException("Authentication required");
        }
        return user;
    }

    /**
     * Customer profile DTO for the authenticated user.
     */
    public record CustomerMeResponse(
            String id,
            String userId,
            String fullName,
            String phoneNumber,
            String defaultDeliveryAddress) {
    }

    /**
     * Restaurant summary DTO.
     */
    public record RestaurantSummary(
            String id,
            String ownerUserId,
            String name,
            String address,
            String phoneNumber,
            boolean open,
            Double latitude,
            Double longitude) {
    }

    /**
     * Rider profile DTO including live capacity counters.
     */
    public record RiderMeResponse(
            String id,
            String userId,
            String fullName,
            String phoneNumber,
            String status,
            int maxCapacity,
            int activeOrderCount) {
    }

    /**
     * Order list item scoped to the authenticated caller.
     */
    public record OrderListItem(
            String id,
            String customerId,
            String restaurantId,
            String restaurantName,
            String status,
            String paymentStatus,
            String deliveryAddress,
            String currency,
            BigDecimal total,
            Instant placedAt,
            Instant updatedAt,
            String activeRiderId,
            String activeRiderName) {
    }

    /**
     * Rider delivery assignment summary.
     */
    public record RiderAssignmentSummary(
            String assignmentId,
            String offerId,
            String orderId,
            String assignmentStatus,
            String orderStatus,
            String deliveryAddress,
            BigDecimal total,
            String currency,
            String restaurantName,
            Instant assignedAt,
            Instant pickedUpAt,
            Instant completedAt) {
    }
}
