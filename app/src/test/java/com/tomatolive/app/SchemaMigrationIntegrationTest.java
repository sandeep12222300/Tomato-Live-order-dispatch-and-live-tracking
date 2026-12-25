package com.tomatolive.app;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies Flyway migrations, Hibernate schema validation, indexes, and PostgreSQL constraints
 * against a real PostgreSQL 16 container.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class SchemaMigrationIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @MockBean
    private RedisConnectionFactory redisConnectionFactory;

    @MockBean
    private ReactiveRedisConnectionFactory reactiveRedisConnectionFactory;

    private final JdbcTemplate jdbc;

    @Autowired
    SchemaMigrationIntegrationTest(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("management.health.redis.enabled", () -> "false");
        registry.add("tomatolive.tracking.pubsub.enabled", () -> "false");
        registry.add("tomatolive.security.jwt.secret", () -> "integration-test-secret-key-at-least-32-chars");
        registry.add("tomatolive.security.jwt.ttl-seconds", () -> "3600");
        registry.add("tomatolive.payment.webhook.secret", () -> "whsec_test_secret");
    }

    @Test
    void flywayCreatesAllRequiredTablesAndIndexes() {
        List<String> tables = jdbc.queryForList(
                "SELECT tablename FROM pg_tables WHERE schemaname = 'public'", String.class);
        assertThat(tables).contains(
                "users",
                "customers",
                "restaurants",
                "riders",
                "orders",
                "order_items",
                "payments",
                "dispatch_offers",
                "rider_assignments",
                "processed_webhooks",
                "idempotency_keys",
                "order_events",
                "outbox_events"
        );

        List<String> indexes = jdbc.queryForList(
                "SELECT indexname FROM pg_indexes WHERE schemaname = 'public'", String.class);
        assertThat(indexes).contains(
                "idx_orders_customer_placed_at",
                "idx_orders_restaurant_status_placed_at",
                "idx_orders_status",
                "uq_rider_assignments_one_active_per_order",
                "idx_rider_assignments_active_rider",
                "uq_dispatch_offers_order_rider",
                "idx_dispatch_offers_pending_expiry",
                "idx_outbox_events_unpublished"
        );
    }

    @Test
    void enforcesOneActiveAssignmentAndUniqueOffersAndNoCascadeDelete() {
        UUID customerUserId = insertUser("customer-" + UUID.randomUUID() + "@example.com", "CUSTOMER");
        UUID ownerUserId = insertUser("owner-" + UUID.randomUUID() + "@example.com", "RESTAURANT");
        UUID riderUser1 = insertUser("rider1-" + UUID.randomUUID() + "@example.com", "RIDER");
        UUID riderUser2 = insertUser("rider2-" + UUID.randomUUID() + "@example.com", "RIDER");

        UUID customerId = insertCustomer(customerUserId, "+91" + Math.abs(customerUserId.hashCode()));
        UUID restaurantId = insertRestaurant(ownerUserId);
        UUID riderId1 = insertRider(riderUser1, "+92" + Math.abs(riderUser1.hashCode()), 2, 0);
        UUID riderId2 = insertRider(riderUser2, "+93" + Math.abs(riderUser2.hashCode()), 1, 0);

        UUID orderId = insertOrder(customerId, restaurantId);
        insertOrderItem(orderId);
        insertPayment(orderId);

        // Duplicate dispatch offer for same order + rider must fail
        Instant now = Instant.now();
        insertOffer(orderId, riderId1, now, now.plusSeconds(60));
        assertThatThrownBy(() -> insertOffer(orderId, riderId1, now, now.plusSeconds(120)))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Cancelled historical assignment + one ACTIVE assignment allowed
        insertAssignment(orderId, riderId1, "CANCELLED");
        insertAssignment(orderId, riderId2, "ACTIVE");

        // Second active assignment for same order must fail (partial unique index)
        assertThatThrownBy(() -> insertAssignment(orderId, riderId1, "PICKED_UP"))
                .isInstanceOf(DataIntegrityViolationException.class);

        // Cascading delete is blocked by ON DELETE RESTRICT
        assertThatThrownBy(() -> jdbc.update("DELETE FROM orders WHERE id = ?", orderId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void enforcesRiderCapacityAndOutboxConstraints() {
        UUID riderUserZero = insertUser("rider0-" + UUID.randomUUID() + "@example.com", "RIDER");
        assertThatThrownBy(() -> insertRider(riderUserZero, "+94" + Math.abs(riderUserZero.hashCode()), 0, 0))
                .isInstanceOf(DataIntegrityViolationException.class);

        UUID riderUserOver = insertUser("riderover-" + UUID.randomUUID() + "@example.com", "RIDER");
        assertThatThrownBy(() -> insertRider(riderUserOver, "+95" + Math.abs(riderUserOver.hashCode()), 1, 2))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO outbox_events (id, aggregate_type, aggregate_id, event_type, payload, status, "
                        + "retry_count, created_at, published_at) VALUES (?, ?, ?, ?, ?::jsonb, ?, ?, ?, NULL)",
                UUID.randomUUID(), "Order", UUID.randomUUID(), "OrderCreated", "{}", "PUBLISHED", 0,
                Timestamp.from(Instant.now())))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private UUID insertUser(String email, String role) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, password_hash, role) VALUES (?, ?, ?, ?)",
                id, email, "$2a$10$hashvalue", role);
        return id;
    }

    private UUID insertCustomer(UUID userId, String phone) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO customers (id, user_id, full_name, phone_number) VALUES (?, ?, ?, ?)",
                id, userId, "Test Customer", phone);
        return id;
    }

    private UUID insertRestaurant(UUID ownerUserId) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO restaurants (id, owner_user_id, name, address, phone_number, is_open) "
                        + "VALUES (?, ?, ?, ?, ?, TRUE)",
                id, ownerUserId, "Tomato Kitchen", "12 MG Road", "9000000001");
        return id;
    }

    private UUID insertRider(UUID userId, String phone, int maxCapacity, int activeCount) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO riders (id, user_id, full_name, phone_number, status, max_capacity, "
                        + "active_order_count) VALUES (?, ?, ?, ?, 'AVAILABLE', ?, ?)",
                id, userId, "Test Rider", phone, maxCapacity, activeCount);
        return id;
    }

    private UUID insertOrder(UUID customerId, UUID restaurantId) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO orders (id, customer_id, restaurant_id, status, delivery_address, currency, "
                        + "subtotal_amount, delivery_fee, tax_amount, total_amount) "
                        + "VALUES (?, ?, ?, 'PLACED', '12 MG Road', 'INR', ?, ?, ?, ?)",
                id, customerId, restaurantId,
                new BigDecimal("200.00"), new BigDecimal("30.00"),
                new BigDecimal("10.00"), new BigDecimal("240.00"));
        return id;
    }

    private void insertOrderItem(UUID orderId) {
        jdbc.update("INSERT INTO order_items (id, order_id, menu_item_id, name, quantity, unit_price, line_total) "
                        + "VALUES (?, ?, 'item-1', 'Pasta', 2, ?, ?)",
                UUID.randomUUID(), orderId, new BigDecimal("100.00"), new BigDecimal("200.00"));
    }

    private void insertPayment(UUID orderId) {
        jdbc.update("INSERT INTO payments (id, order_id, amount, currency, status, method, idempotency_key) "
                        + "VALUES (?, ?, ?, 'INR', 'PENDING', 'CARD', ?)",
                UUID.randomUUID(), orderId, new BigDecimal("240.00"), "pay-" + UUID.randomUUID());
    }

    private void insertOffer(UUID orderId, UUID riderId, Instant offeredAt, Instant expiresAt) {
        jdbc.update("INSERT INTO dispatch_offers (id, order_id, rider_id, status, offered_at, expires_at) "
                        + "VALUES (?, ?, ?, 'PENDING', ?, ?)",
                UUID.randomUUID(), orderId, riderId, Timestamp.from(offeredAt), Timestamp.from(expiresAt));
    }

    private void insertAssignment(UUID orderId, UUID riderId, String status) {
        jdbc.update("INSERT INTO rider_assignments (id, order_id, rider_id, status) VALUES (?, ?, ?, ?)",
                UUID.randomUUID(), orderId, riderId, status);
    }
}
