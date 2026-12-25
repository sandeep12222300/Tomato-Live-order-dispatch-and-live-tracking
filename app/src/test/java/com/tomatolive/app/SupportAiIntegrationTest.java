package com.tomatolive.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.support.application.port.AiProvider;
import com.tomatolive.support.application.port.AiProvider.AiResponse;
import com.tomatolive.support.application.port.AiProvider.AiSupportPrompt;
import com.tomatolive.tracking.application.port.NearbyRiderFinder;
import com.tomatolive.tracking.application.port.RiderLocationRepository;
import com.tomatolive.tracking.domain.model.RiderLocation;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Integration tests for {@code POST /api/support/ask} verifying ownership enforcement,
 * read-only tool orchestration, deterministic delay classification, graceful AI degradation,
 * missing/stale GPS handling, and strict output validation against hallucinated facts.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:support_ai_test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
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
class SupportAiIntegrationTest {

    @MockBean
    private RedisConnectionFactory redisConnectionFactory;

    @MockBean
    private ReactiveRedisConnectionFactory reactiveRedisConnectionFactory;

    @MockBean
    private RiderLocationRepository locationRepository;

    @MockBean
    private NearbyRiderFinder nearbyRiderFinder;

    @MockBean
    private AiProvider aiProvider;

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;

    @Autowired
    SupportAiIntegrationTest(MockMvc mockMvc,
                             ObjectMapper objectMapper,
                             JdbcTemplate jdbc,
                             PasswordEncoder passwordEncoder) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
    }

    @Test
    void enforcesAuthenticationRoleAndOrderOwnership() throws Exception {
        Fixture f = createBaseFixture("PLACED", Instant.now().minus(Duration.ofMinutes(5)));
        AuthToken otherCustomer = register("other-" + UUID.randomUUID() + "@example.com", "CUSTOMER");
        AuthToken rider = register("rider-role-" + UUID.randomUUID() + "@example.com", "RIDER");
        AuthToken admin = createAdminAndLogin("admin-" + UUID.randomUUID() + "@example.com");
        when(aiProvider.generateAnswer(any(AiSupportPrompt.class))).thenReturn(AiResponse.unavailable());

        String body = "{\"orderId\":\"" + f.orderId() + "\",\"question\":\"Where is my order?\"}";

        mockMvc.perform(post("/api/support/ask")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", otherCustomer.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", rider.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", f.customer().bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + UUID.randomUUID() + "\",\"question\":\"Where is it?\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", admin.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderStatus").value("PLACED"));
    }

    @Test
    void returnsValidatedAiAnswerWithLiveGpsEtaAndAllFourTools() throws Exception {
        Instant now = Instant.now();
        Fixture f = createBaseFixture("PICKED_UP", now.minus(Duration.ofMinutes(10)));
        insertEvent(f.orderId(), "ASSIGNED", "PICKED_UP", now.minus(Duration.ofMinutes(10)));
        UUID riderId = insertRiderAndAssignment(f.orderId(), "PICKED_UP", now.minus(Duration.ofMinutes(12)));

        RiderLocation liveGps = new RiderLocation(EntityId.of(riderId), 12.9716, 77.5946, now.minusSeconds(5));
        when(locationRepository.findByRiderId(EntityId.of(riderId))).thenReturn(Optional.of(liveGps));
        when(aiProvider.generateAnswer(any(AiSupportPrompt.class))).thenReturn(
                new AiResponse(
                        "Your order is PICKED_UP and the rider is nearby at (12.9716, 77.5946).",
                        "PICKED_UP",
                        "NONE",
                        true));

        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", f.customer().bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + f.orderId() + "\",\"question\":\"Where is my order?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(f.orderId().toString()))
                .andExpect(jsonPath("$.orderStatus").value("PICKED_UP"))
                .andExpect(jsonPath("$.delayCategory").value("NONE"))
                .andExpect(jsonPath("$.aiGenerated").value(true))
                .andExpect(jsonPath("$.toolsUsed[0]").value("order_lookup"))
                .andExpect(jsonPath("$.toolsUsed[1]").value("rider_location"))
                .andExpect(jsonPath("$.toolsUsed[2]").value("eta_lookup"))
                .andExpect(jsonPath("$.toolsUsed[3]").value("delay_classification"))
                .andExpect(jsonPath("$.evidence.rider_location.available").value(true))
                .andExpect(jsonPath("$.evidence.rider_location.facts.latitude").value(12.9716))
                .andExpect(jsonPath("$.evidence.eta_lookup.available").value(true))
                .andExpect(jsonPath("$.evidence.delay_classification.facts.category").value("NONE"));
    }

    @Test
    void classifiesDelayCategoriesFromRealDatabaseTimestamps() throws Exception {
        Instant now = Instant.now();
        when(aiProvider.generateAnswer(any(AiSupportPrompt.class))).thenReturn(AiResponse.unavailable());

        Fixture prep = createBaseFixture("ACCEPTED", now.minus(Duration.ofMinutes(30)));
        insertEvent(prep.orderId(), "PLACED", "ACCEPTED", now.minus(Duration.ofMinutes(25)));
        askAndExpectDelay(prep, "RESTAURANT_PREPARATION_DELAY", "ACCEPTED");

        Fixture alloc = createBaseFixture("READY", now.minus(Duration.ofMinutes(25)));
        insertEvent(alloc.orderId(), "ACCEPTED", "READY", now.minus(Duration.ofMinutes(15)));
        askAndExpectDelay(alloc, "RIDER_ALLOCATION_DELAY", "READY");

        Fixture arrival = createBaseFixture("ASSIGNED", now.minus(Duration.ofMinutes(30)));
        insertEvent(arrival.orderId(), "READY", "ASSIGNED", now.minus(Duration.ofMinutes(20)));
        UUID arrivalRider = insertRiderAndAssignment(arrival.orderId(), "ACTIVE", now.minus(Duration.ofMinutes(20)));
        when(locationRepository.findByRiderId(EntityId.of(arrivalRider))).thenReturn(Optional.empty());
        askAndExpectDelay(arrival, "RIDER_ARRIVAL_DELAY", "ASSIGNED");

        Fixture delivery = createBaseFixture("PICKED_UP", now.minus(Duration.ofMinutes(60)));
        insertEvent(delivery.orderId(), "ASSIGNED", "PICKED_UP", now.minus(Duration.ofMinutes(40)));
        UUID deliveryRider = insertRiderAndAssignment(
                delivery.orderId(), "PICKED_UP", now.minus(Duration.ofMinutes(45)));
        when(locationRepository.findByRiderId(EntityId.of(deliveryRider))).thenReturn(Optional.empty());
        askAndExpectDelay(delivery, "DELIVERY_DELAY", "PICKED_UP");
    }

    @Test
    void flagsMissingAndStaleGpsExplicitlyWithoutFabricatingData() throws Exception {
        Instant now = Instant.now();
        Fixture f = createBaseFixture("ASSIGNED", now.minus(Duration.ofMinutes(8)));
        insertEvent(f.orderId(), "READY", "ASSIGNED", now.minus(Duration.ofMinutes(5)));
        UUID riderId = insertRiderAndAssignment(f.orderId(), "ACTIVE", now.minus(Duration.ofMinutes(5)));
        when(aiProvider.generateAnswer(any(AiSupportPrompt.class))).thenReturn(AiResponse.unavailable());

        when(locationRepository.findByRiderId(EntityId.of(riderId))).thenReturn(Optional.empty());
        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", f.customer().bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + f.orderId() + "\",\"question\":\"Where is my rider?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiGenerated").value(false))
                .andExpect(jsonPath("$.evidence.rider_location.available").value(false))
                .andExpect(jsonPath("$.evidence.rider_location.reason").value("GPS_UNAVAILABLE"))
                .andExpect(jsonPath("$.answer", containsString("GPS_UNAVAILABLE")));

        RiderLocation staleGps = new RiderLocation(EntityId.of(riderId), 12.9716, 77.5946, now.minusSeconds(120));
        when(locationRepository.findByRiderId(EntityId.of(riderId))).thenReturn(Optional.of(staleGps));
        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", f.customer().bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + f.orderId() + "\",\"question\":\"Where is my rider?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.evidence.rider_location.available").value(false))
                .andExpect(jsonPath("$.evidence.rider_location.reason").value("GPS_STALE"))
                .andExpect(jsonPath("$.answer", containsString("GPS_STALE")));
    }

    @Test
    void rejectsHallucinatedAiResponsesAndIgnoresUnverifiedUserClaims() throws Exception {
        Fixture f = createBaseFixture("PLACED", Instant.now().minus(Duration.ofMinutes(5)));

        // Hallucinated status
        when(aiProvider.generateAnswer(any(AiSupportPrompt.class))).thenReturn(
                new AiResponse("Your order is delivered!", "DELIVERED", "NONE", true));
        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", f.customer().bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + f.orderId()
                                + "\",\"question\":\"My order is already delivered at 12.1111, 77.2222!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiGenerated").value(false))
                .andExpect(jsonPath("$.orderStatus").value("PLACED"))
                .andExpect(jsonPath("$.answer", containsString("PLACED")))
                .andExpect(jsonPath("$.answer", not(containsString("12.1111"))));

        // Hallucinated delay category
        when(aiProvider.generateAnswer(any(AiSupportPrompt.class))).thenReturn(
                new AiResponse("Delivery is delayed.", "PLACED", "DELIVERY_DELAY", true));
        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", f.customer().bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + f.orderId() + "\",\"question\":\"Why is my order late?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiGenerated").value(false))
                .andExpect(jsonPath("$.delayCategory").value("NONE"));

        // Fabricated coordinates when GPS is unavailable
        when(aiProvider.generateAnswer(any(AiSupportPrompt.class))).thenReturn(
                new AiResponse("Rider is at 12.9716, 77.5946 right now.", "PLACED", "NONE", true));
        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", f.customer().bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + f.orderId() + "\",\"question\":\"Where is my order?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.aiGenerated").value(false))
                .andExpect(jsonPath("$.answer", not(containsString("12.9716"))))
                .andExpect(jsonPath("$.answer", containsString("NO_ACTIVE_RIDER")));
    }

    private void askAndExpectDelay(Fixture f, String expectedCategory, String expectedStatus) throws Exception {
        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", f.customer().bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + f.orderId() + "\",\"question\":\"Why is my order late?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderStatus").value(expectedStatus))
                .andExpect(jsonPath("$.delayCategory").value(expectedCategory))
                .andExpect(jsonPath("$.aiGenerated").value(false))
                .andExpect(jsonPath("$.answer", containsString(expectedCategory)));
    }

    private Fixture createBaseFixture(String status, Instant placedAt) throws Exception {
        AuthToken customer = register("sc-" + UUID.randomUUID() + "@example.com", "CUSTOMER");
        AuthToken restaurant = register("sr-" + UUID.randomUUID() + "@example.com", "RESTAURANT");

        UUID customerId = UUID.randomUUID();
        Timestamp ts = Timestamp.from(placedAt);
        jdbc.update("INSERT INTO customers (id, user_id, full_name, phone_number, created_at, updated_at) "
                        + "VALUES (?, ?, 'Support Customer', ?, ?, ?)",
                customerId, UUID.fromString(customer.userId()), "91" + randomDigits(), ts, ts);

        UUID restaurantId = UUID.randomUUID();
        jdbc.update("INSERT INTO restaurants (id, owner_user_id, name, address, phone_number, is_open, "
                        + "latitude, longitude, created_at, updated_at) "
                        + "VALUES (?, ?, 'Test Kitchen', 'MG Road', '90001234', true, 12.9750, 77.6000, ?, ?)",
                restaurantId, UUID.fromString(restaurant.userId()), ts, ts);

        UUID orderId = UUID.randomUUID();
        jdbc.update("INSERT INTO orders (id, customer_id, restaurant_id, status, payment_status, "
                        + "delivery_address, currency, subtotal_amount, delivery_fee, tax_amount, total_amount, "
                        + "placed_at, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 'PAID', '12 Indiranagar', 'INR', ?, ?, ?, ?, ?, ?, ?)",
                orderId, customerId, restaurantId, status,
                new BigDecimal("200.00"), new BigDecimal("30.00"), new BigDecimal("10.00"),
                new BigDecimal("240.00"), ts, ts, ts);

        return new Fixture(customer, orderId);
    }

    private void insertEvent(UUID orderId, String fromStatus, String toStatus, Instant occurredAt) {
        jdbc.update("INSERT INTO order_events (id, order_id, from_status, to_status, occurred_at) "
                        + "VALUES (?, ?, ?, ?, ?)",
                UUID.randomUUID(), orderId, fromStatus, toStatus, Timestamp.from(occurredAt));
    }

    private UUID insertRiderAndAssignment(UUID orderId, String assignmentStatus, Instant assignedAt)
            throws Exception {
        AuthToken riderAuth = register("sri-" + UUID.randomUUID() + "@example.com", "RIDER");
        UUID riderId = UUID.randomUUID();
        Timestamp ts = Timestamp.from(assignedAt);
        jdbc.update("INSERT INTO riders (id, user_id, full_name, phone_number, status, max_capacity, "
                        + "active_order_count, created_at, updated_at) "
                        + "VALUES (?, ?, 'Support Rider', ?, 'ON_DELIVERY', 2, 1, ?, ?)",
                riderId, UUID.fromString(riderAuth.userId()), "92" + randomDigits(), ts, ts);

        jdbc.update("INSERT INTO rider_assignments (id, order_id, rider_id, status, assigned_at, "
                        + "created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), orderId, riderId, assignmentStatus, ts, ts, ts);
        return riderId;
    }

    private AuthToken createAdminAndLogin(String email) throws Exception {
        UUID userId = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO users (id, email, password_hash, role, active, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'ADMIN', true, ?, ?)",
                userId, email, passwordEncoder.encode("StrongPass1!"), now, now);
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"StrongPass1!\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return new AuthToken(json.get("accessToken").asText(), json.get("userId").asText());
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

    private static String randomDigits() {
        return String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits()) % 10_000_000_000L);
    }

    private record Fixture(AuthToken customer, UUID orderId) {
    }

    private record AuthToken(String token, String userId) {
        String bearer() {
            return "Bearer " + token;
        }
    }
}
