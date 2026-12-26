package com.tomatolive.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end integration tests for order creation, server-side pricing, idempotency,
 * state machine transitions, actor permissions, order audit events, and outbox publishing.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:order_test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "management.health.redis.enabled=false",
        "tomatolive.tracking.pubsub.enabled=false",
        "tomatolive.security.jwt.secret=test-secret-key-that-is-long-enough-for-hmac-256",
        "tomatolive.security.jwt.ttl-seconds=3600",
        "tomatolive.security.jwt.issuer=tomatolive",
        "tomatolive.payment.webhook.secret=whsec_test_secret"
})
class OrderManagementIntegrationTest {

    @MockBean
    private RedisConnectionFactory redisConnectionFactory;

    @MockBean
    private ReactiveRedisConnectionFactory reactiveRedisConnectionFactory;

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbc;

    @Autowired
    OrderManagementIntegrationTest(MockMvc mockMvc,
                                   ObjectMapper objectMapper,
                                   JdbcTemplate jdbc) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.jdbc = jdbc;
    }

    @Test
    void createsOrderWithServerCalculatedTotalAndHandlesIdempotency() throws Exception {
        AuthToken customer = register("oc-" + UUID.randomUUID() + "@example.com", "CUSTOMER");
        AuthToken restaurant = register("or-" + UUID.randomUUID() + "@example.com", "RESTAURANT");

        insertCustomer(UUID.fromString(customer.userId()), "96" + Math.abs(customer.userId().hashCode()));
        UUID restaurantId = insertRestaurant(UUID.fromString(restaurant.userId()), true);

        // Client deliberately sends spoofed total=0.01 and status=DELIVERED — server ignores both
        String payload = """
                {
                  "restaurantId": "%s",
                  "deliveryAddress": "42 Brigade Road",
                  "currency": "INR",
                  "total": 0.01,
                  "status": "DELIVERED",
                  "items": [
                    { "menuItemId": "m-1", "name": "Dosa", "quantity": 2, "unitPrice": 150.00 }
                  ]
                }
                """.formatted(restaurantId);

        MvcResult first = mockMvc.perform(post("/api/orders")
                        .header("Authorization", customer.bearer())
                        .header("Idempotency-Key", "idem-order-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andExpect(jsonPath("$.status").value("PLACED"))
                // subtotal=300.00 + delivery=30.00 + tax(5%)=15.00 = 345.00
                .andExpect(jsonPath("$.total").value(345.00))
                .andReturn();

        String orderId = objectMapper.readTree(first.getResponse().getContentAsString()).get("id").asText();

        // Identical retry replays exact original response with no duplicate order
        mockMvc.perform(post("/api/orders")
                        .header("Authorization", customer.bearer())
                        .header("Idempotency-Key", "idem-order-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.id").value(orderId))
                .andExpect(jsonPath("$.total").value(345.00));

        // Same key with DIFFERENT payload returns 409 Conflict
        String alteredPayload = payload.replace("\"quantity\": 2", "\"quantity\": 3");
        mockMvc.perform(post("/api/orders")
                        .header("Authorization", customer.bearer())
                        .header("Idempotency-Key", "idem-order-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(alteredPayload))
                .andExpect(status().isConflict());

        Integer orderCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE id = ?", Integer.class, UUID.fromString(orderId));
        assertThat(orderCount).isEqualTo(1);

        // Customer reads own order
        mockMvc.perform(get("/api/orders/" + orderId).header("Authorization", customer.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(orderId))
                .andExpect(jsonPath("$.status").value("PLACED"))
                .andExpect(jsonPath("$.total").value(345.00));
    }

    @Test
    void enforcesFullLifecycleActorPermissionsAuditEventsAndOutbox() throws Exception {
        AuthToken customer = register("lc-" + UUID.randomUUID() + "@example.com", "CUSTOMER");
        AuthToken restaurant = register("lr-" + UUID.randomUUID() + "@example.com", "RESTAURANT");
        AuthToken rider = register("ld-" + UUID.randomUUID() + "@example.com", "RIDER");

        insertCustomer(UUID.fromString(customer.userId()), "97" + Math.abs(customer.userId().hashCode()));
        UUID restaurantId = insertRestaurant(UUID.fromString(restaurant.userId()), true);
        UUID riderId = insertRider(UUID.fromString(rider.userId()), "98" + Math.abs(rider.userId().hashCode()));

        String createBody = """
                {
                  "restaurantId": "%s",
                  "deliveryAddress": "10 Indiranagar",
                  "items": [
                    { "menuItemId": "p-1", "name": "Biryani", "quantity": 1, "unitPrice": 200.00 }
                  ]
                }
                """.formatted(restaurantId);

        MvcResult created = mockMvc.perform(post("/api/orders")
                        .header("Authorization", customer.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody))
                .andExpect(status().isCreated())
                .andReturn();
        String orderId = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asText();

        // Customer cannot accept or jump straight to DELIVERED
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", customer.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", restaurant.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DELIVERED\"}"))
                .andExpect(status().isUnprocessableEntity());

        // Unpaid order CANNOT be accepted (M6 requirement)
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", restaurant.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\",\"reason\":\"Premature accept\"}"))
                .andExpect(status().isUnprocessableEntity());

        // Mark order as paid (simulating verified payment.succeeded webhook)
        jdbc.update("UPDATE orders SET payment_status = 'PAID', paid_at = ? WHERE id = ?",
                Timestamp.from(Instant.now()), UUID.fromString(orderId));

        // PLACED -> ACCEPTED (RESTAURANT)
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", restaurant.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\",\"reason\":\"Kitchen accepted\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));

        // Customer CANNOT mark order READY
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", customer.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"READY\"}"))
                .andExpect(status().isForbidden());

        // ACCEPTED -> READY (RESTAURANT) -> writes ORDER_READY outbox event atomically
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", restaurant.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"READY\",\"reason\":\"Packed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"));

        Integer outboxCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ? AND event_type = 'ORDER_READY' "
                        + "AND status = 'PENDING'",
                Integer.class, UUID.fromString(orderId));
        assertThat(outboxCount).isEqualTo(1);

        // Restaurant cannot set internal ASSIGNED state
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", restaurant.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ASSIGNED\"}"))
                .andExpect(status().isForbidden());

        // Unassigned rider CANNOT pick up order (bypasses dispatch)
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", rider.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PICKED_UP\"}"))
                .andExpect(status().isForbidden());

        // Assign rider (simulating accepted dispatch offer)
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO rider_assignments (id, order_id, rider_id, status, assigned_at, "
                        + "created_at, updated_at) VALUES (?, ?, ?, 'ACTIVE', ?, ?, ?)",
                UUID.randomUUID(), UUID.fromString(orderId), riderId, now, now, now);

        // READY -> PICKED_UP (assigned RIDER)
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", rider.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PICKED_UP\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PICKED_UP"));

        // PICKED_UP -> DELIVERED (RIDER)
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", rider.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DELIVERED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"));

        // Audit trail has 5 transitions: PLACED, ACCEPTED, READY, PICKED_UP, DELIVERED
        Integer eventCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM order_events WHERE order_id = ?",
                Integer.class, UUID.fromString(orderId));
        assertThat(eventCount).isEqualTo(5);
    }

    private AuthToken register(String email, String role) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"StrongPass1!\",\"role\":\""
                                + role + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return new AuthToken(json.get("accessToken").asText(), json.get("userId").asText());
    }

    private void insertCustomer(UUID userId, String phone) {
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO customers (id, user_id, full_name, phone_number, created_at, updated_at) "
                + "VALUES (?, ?, 'Customer', ?, ?, ?)", UUID.randomUUID(), userId, phone, now, now);
    }

    private UUID insertRestaurant(UUID ownerUserId, boolean open) {
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO restaurants (id, owner_user_id, name, address, phone_number, is_open, "
                + "created_at, updated_at) VALUES (?, ?, 'Kitchen', 'Addr', '9000', ?, ?, ?)",
                id, ownerUserId, open, now, now);
        return id;
    }

    private UUID insertRider(UUID userId, String phone) {
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO riders (id, user_id, full_name, phone_number, status, max_capacity, "
                + "active_order_count, created_at, updated_at) VALUES (?, ?, 'Rider', ?, 'AVAILABLE', 2, 0, ?, ?)",
                id, userId, phone, now, now);
        return id;
    }

    private record AuthToken(String token, String userId) {
        String bearer() {
            return "Bearer " + token;
        }
    }
}
