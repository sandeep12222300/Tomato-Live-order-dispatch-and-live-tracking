package com.tomatolive.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.app.tracking.SseEmitterRegistry;
import com.tomatolive.tracking.domain.model.TrackingEvent;
import com.tomatolive.tracking.domain.model.TrackingEventType;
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
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for SSE tracking authorization, initial snapshots, reconnection,
 * multi-subscriber delivery, and subscriber cleanup.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:sse_test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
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
class OrderTrackingSseIntegrationTest {

    @MockBean
    private RedisConnectionFactory redisConnectionFactory;

    @MockBean
    private ReactiveRedisConnectionFactory reactiveRedisConnectionFactory;

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbc;
    private final SseEmitterRegistry emitterRegistry;

    @Autowired
    OrderTrackingSseIntegrationTest(MockMvc mockMvc,
                                    ObjectMapper objectMapper,
                                    JdbcTemplate jdbc,
                                    SseEmitterRegistry emitterRegistry) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.jdbc = jdbc;
        this.emitterRegistry = emitterRegistry;
    }

    @Test
    void enforcesOwnershipRejectsUnauthorizedAndStreamsInitialEventsWithReconnect() throws Exception {
        AuthToken owner = register("sse-owner-" + UUID.randomUUID() + "@example.com", "CUSTOMER");
        AuthToken other = register("sse-other-" + UUID.randomUUID() + "@example.com", "CUSTOMER");
        AuthToken restaurant = register("sse-rest-" + UUID.randomUUID() + "@example.com", "RESTAURANT");

        UUID customerId = insertCustomer(UUID.fromString(owner.userId()), "83" + Math.abs(owner.userId().hashCode()));
        UUID restaurantId = insertRestaurant(UUID.fromString(restaurant.userId()));
        UUID orderId = insertOrder(customerId, restaurantId);

        // Unauthenticated -> 401
        mockMvc.perform(get("/api/orders/" + orderId + "/track"))
                .andExpect(status().isUnauthorized());

        // Another customer -> 403
        mockMvc.perform(get("/api/orders/" + orderId + "/track")
                        .header("Authorization", other.bearer()))
                .andExpect(status().isForbidden());

        // Owner subscribes with Last-Event-ID (reconnection)
        MvcResult result = mockMvc.perform(get("/api/orders/" + orderId + "/track")
                        .header("Authorization", owner.bearer())
                        .header("Last-Event-ID", "evt-prev-42"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Accel-Buffering", "no"))
                .andReturn();

        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("event:order_status");
        assertThat(body).contains("\"reconnected\":true");
        assertThat(body).contains("\"lastEventId\":\"evt-prev-42\"");
        assertThat(body).contains("event:rider_location");
        assertThat(body).contains("GPS_UNAVAILABLE");
        assertThat(body).contains("event:eta_update");
    }

    @Test
    void supportsMultipleSubscribersAndCleansUpDisconnectedEmitters() {
        String orderId = UUID.randomUUID().toString();
        SseEmitter e1 = emitterRegistry.register(orderId, 60_000L);
        SseEmitter e2 = emitterRegistry.register(orderId, 60_000L);
        assertThat(emitterRegistry.activeSubscriberCount(orderId)).isEqualTo(2);

        emitterRegistry.broadcast(new TrackingEvent(
                UUID.randomUUID().toString(),
                orderId,
                TrackingEventType.RIDER_LOCATION,
                Map.of("latitude", 12.97, "longitude", 77.59),
                Instant.now()));

        emitterRegistry.remove(orderId, e1);
        assertThat(emitterRegistry.activeSubscriberCount(orderId)).isEqualTo(1);

        emitterRegistry.remove(orderId, e2);
        assertThat(emitterRegistry.activeSubscriberCount(orderId)).isZero();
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

    private UUID insertCustomer(UUID userId, String phone) {
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO customers (id, user_id, full_name, phone_number, created_at, updated_at) "
                + "VALUES (?, ?, 'Customer', ?, ?, ?)", id, userId, phone, now, now);
        return id;
    }

    private UUID insertRestaurant(UUID ownerUserId) {
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO restaurants (id, owner_user_id, name, address, phone_number, is_open, "
                + "latitude, longitude, created_at, updated_at) VALUES (?, ?, 'Rest', 'Addr', '9000', TRUE, "
                + "12.9716, 77.5946, ?, ?)", id, ownerUserId, now, now);
        return id;
    }

    private UUID insertOrder(UUID customerId, UUID restaurantId) {
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO orders (id, customer_id, restaurant_id, status, payment_status, "
                        + "delivery_address, currency, subtotal_amount, delivery_fee, tax_amount, total_amount, "
                        + "placed_at, created_at, updated_at) VALUES (?, ?, ?, 'PLACED', 'AWAITING_PAYMENT', "
                        + "'Addr', 'INR', 100.00, 0.00, 0.00, 100.00, ?, ?, ?)",
                id, customerId, restaurantId, now, now, now);
        return id;
    }

    private record AuthToken(String token, String userId) {
        String bearer() {
            return "Bearer " + token;
        }
    }
}
