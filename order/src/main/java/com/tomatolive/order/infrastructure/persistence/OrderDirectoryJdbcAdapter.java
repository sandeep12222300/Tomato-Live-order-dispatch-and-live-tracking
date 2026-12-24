package com.tomatolive.order.infrastructure.persistence;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.order.application.port.OrderDirectoryPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * JDBC adapter providing read-only lookups for customer, restaurant, and active rider assignment ownership.
 */
@Repository
public class OrderDirectoryJdbcAdapter implements OrderDirectoryPort {

    private final JdbcTemplate jdbcTemplate;

    public OrderDirectoryJdbcAdapter(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public Optional<EntityId> findCustomerIdByUserId(EntityId userId) {
        List<UUID> ids = jdbcTemplate.query(
                "SELECT id FROM customers WHERE user_id = ?",
                (rs, rowNum) -> rs.getObject("id", UUID.class),
                userId.value());
        return ids.stream().findFirst().map(EntityId::of);
    }

    @Override
    public Optional<EntityId> findCustomerOwnerUserId(EntityId customerId) {
        List<UUID> ids = jdbcTemplate.query(
                "SELECT user_id FROM customers WHERE id = ?",
                (rs, rowNum) -> rs.getObject("user_id", UUID.class),
                customerId.value());
        return ids.stream().findFirst().map(EntityId::of);
    }

    @Override
    public Optional<RestaurantSnapshot> findRestaurantById(EntityId restaurantId) {
        List<RestaurantSnapshot> results = jdbcTemplate.query(
                "SELECT id, owner_user_id, is_open FROM restaurants WHERE id = ?",
                (rs, rowNum) -> new RestaurantSnapshot(
                        EntityId.of(rs.getObject("id", UUID.class)),
                        EntityId.of(rs.getObject("owner_user_id", UUID.class)),
                        rs.getBoolean("is_open")),
                restaurantId.value());
        return results.stream().findFirst();
    }

    @Override
    public Optional<EntityId> findActiveAssignedRiderUserId(EntityId orderId) {
        List<UUID> ids = jdbcTemplate.query("""
                SELECT r.user_id
                FROM rider_assignments a
                JOIN riders r ON r.id = a.rider_id
                WHERE a.order_id = ? AND a.status IN ('ACTIVE', 'PICKED_UP')
                """,
                (rs, rowNum) -> rs.getObject("user_id", UUID.class),
                orderId.value());
        return ids.stream().findFirst().map(EntityId::of);
    }
}
