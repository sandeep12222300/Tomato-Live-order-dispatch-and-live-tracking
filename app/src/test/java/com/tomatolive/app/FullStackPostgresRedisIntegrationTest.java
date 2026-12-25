package com.tomatolive.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.app.dispatch.DispatchStreamConsumer;
import com.tomatolive.app.dispatch.OutboxRelayScheduler;
import com.tomatolive.payment.infrastructure.webhook.HmacWebhookSignatureVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end integration test running against REAL PostgreSQL 16 and REAL Redis 7 via Testcontainers.
 * Covers onboarding HTTP APIs, authorization, order state machine, payment webhook security,
 * Redis GEO ingestion, outbox -> Redis Streams dispatch, capacity release on delivery,
 * SSE tracking, and grounded AI support.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class FullStackPostgresRedisIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    @SuppressWarnings("resource")
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbc;
    private final HmacWebhookSignatureVerifier signatureVerifier;
    private final OutboxRelayScheduler outboxRelayScheduler;
    private final DispatchStreamConsumer streamConsumer;

    @Autowired
    FullStackPostgresRedisIntegrationTest(MockMvc mockMvc,
                                          ObjectMapper objectMapper,
                                          JdbcTemplate jdbc,
                                          HmacWebhookSignatureVerifier signatureVerifier,
                                          OutboxRelayScheduler outboxRelayScheduler,
                                          DispatchStreamConsumer streamConsumer) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.jdbc = jdbc;
        this.signatureVerifier = signatureVerifier;
        this.outboxRelayScheduler = outboxRelayScheduler;
        this.streamConsumer = streamConsumer;
    }

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        registry.add("tomatolive.security.jwt.secret", () -> "fullstack-test-secret-key-at-least-32-chars");
        registry.add("tomatolive.security.jwt.ttl-seconds", () -> "3600");
        registry.add("tomatolive.payment.webhook.secret", () -> "whsec_aiopen_r2_test");
        registry.add("tomatolive.payment.webhook.tolerance-seconds", () -> "300");
        registry.add("tomatolive.dispatch.outbox-poll-ms", () -> "600000");
        registry.add("tomatolive.dispatch.stream-poll-ms", () -> "600000");
        registry.add("tomatolive.dispatch.recovery-interval-ms", () -> "600000");
        registry.add("tomatolive.dispatch.expiration-sweep-ms", () -> "600000");
    }

    @Test
    void executesCompleteRealHttpLifecycleAcrossPostgresAndRedis() throws Exception {
        // 1. Register users & onboard profiles strictly through HTTP APIs
        AuthToken owner = register("fs-owner-" + UUID.randomUUID() + "@example.com", "CUSTOMER");
        AuthToken intruder = register("fs-intruder-" + UUID.randomUUID() + "@example.com", "CUSTOMER");
        AuthToken restaurant = register("fs-rest-" + UUID.randomUUID() + "@example.com", "RESTAURANT");
        AuthToken rider = register("fs-rider-" + UUID.randomUUID() + "@example.com", "RIDER");

        // Enforce onboarding RBAC
        mockMvc.perform(post("/api/riders")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Bad\",\"phoneNumber\":\"9900000001\",\"maxCapacity\":2}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/customers")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Owner\",\"phoneNumber\":\"91" + digits() + "\"}"))
                .andExpect(status().isCreated());

        MvcResult restResult = mockMvc.perform(post("/api/restaurants")
                        .header("Authorization", restaurant.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Live Kitchen\",\"address\":\"MG Road\",\"phoneNumber\":\"92"
                                + digits() + "\",\"latitude\":12.9716,\"longitude\":77.5946,\"open\":true}"))
                .andExpect(status().isCreated())
                .andReturn();
        String restaurantId = objectMapper.readTree(restResult.getResponse().getContentAsString()).get("id").asText();

        MvcResult riderResult = mockMvc.perform(post("/api/riders")
                        .header("Authorization", rider.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Live Rider\",\"phoneNumber\":\"93" + digits()
                                + "\",\"maxCapacity\":1}"))
                .andExpect(status().isCreated())
                .andReturn();
        String riderId = objectMapper.readTree(riderResult.getResponse().getContentAsString()).get("id").asText();

        // 2. Place order with spoofed total ignored + idempotent replay
        String orderPayload = """
                {
                  "restaurantId": "%s",
                  "deliveryAddress": "12 Indiranagar",
                  "currency": "INR",
                  "total": 0.01,
                  "items": [
                    { "menuItemId": "m-1", "name": "Biryani", "quantity": 2, "unitPrice": 200.00 }
                  ]
                }
                """.formatted(restaurantId);
        MvcResult orderResult = mockMvc.perform(post("/api/orders")
                        .header("Authorization", owner.bearer())
                        .header("Idempotency-Key", "fs-idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PLACED"))
                // 400 + 30 delivery + 20 tax = 450.00
                .andExpect(jsonPath("$.total").value(450.00))
                .andReturn();
        String orderId = objectMapper.readTree(orderResult.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(post("/api/orders")
                        .header("Authorization", owner.bearer())
                        .header("Idempotency-Key", "fs-idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(orderPayload))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.id").value(orderId));

        // 3. Authorization & illegal transitions
        mockMvc.perform(get("/api/orders/" + orderId)
                        .header("Authorization", intruder.bearer()))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DELIVERED\"}"))
                .andExpect(status().isUnprocessableEntity());

        // 4. Payment webhook security & replay deduplication
        byte[] webhookBody = ("{\"id\":\"evt_fs_" + UUID.randomUUID()
                + "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"" + orderId + "\",\"amount\":450}}")
                .getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", "t=" + Instant.now().getEpochSecond() + ",v1=bad")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookBody))
                .andExpect(status().isUnauthorized());

        String sig = signatureVerifier.sign(Instant.now().getEpochSecond(), webhookBody);
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", sig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("processed"));
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", sig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(webhookBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("duplicate"));

        // Payment must NOT auto-accept the order
        mockMvc.perform(get("/api/orders/" + orderId)
                        .header("Authorization", owner.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PLACED"));

        // 5. Real Redis GEO rider location ingestion + stale rejection + wrong rider blocked
        Instant now = Instant.now();
        mockMvc.perform(post("/api/riders/" + riderId + "/location")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":12.9720,\"longitude\":77.5950}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/riders/" + riderId + "/location")
                        .header("Authorization", rider.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":12.9720,\"longitude\":77.5950,\"timestamp\":\""
                                + now + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("accepted"));
        mockMvc.perform(post("/api/riders/" + riderId + "/location")
                        .header("Authorization", rider.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"latitude\":12.9999,\"longitude\":77.9999,\"timestamp\":\""
                                + now.minusSeconds(10) + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("stale_ignored"));

        // 6. Restaurant ACCEPTED -> READY publishes outbox -> Redis Stream -> offer created
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", restaurant.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACCEPTED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
        // Customer cannot mark an ACCEPTED order READY
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"READY\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", restaurant.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"READY\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"));

        outboxRelayScheduler.relayPendingEvents();
        streamConsumer.pollStream();

        MvcResult offersResult = mockMvc.perform(get("/api/riders/" + riderId + "/offers")
                        .header("Authorization", rider.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.offers[0].order_id").value(orderId))
                .andExpect(jsonPath("$.offers[0].status").value("PENDING"))
                .andReturn();
        String offerId = objectMapper.readTree(offersResult.getResponse().getContentAsString())
                .get("offers").get(0).get("offer_id").asText();

        mockMvc.perform(post("/api/riders/" + riderId + "/offers/" + offerId + "/accept")
                        .header("Authorization", rider.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderStatus").value("ASSIGNED"));

        // 7. SSE tracking enforces ownership and delivers live Redis GPS & ETA (never fake data)
        mockMvc.perform(get("/api/orders/" + orderId + "/track")
                        .header("Authorization", intruder.bearer()))
                .andExpect(status().isForbidden());
        MvcResult sseResult = mockMvc.perform(get("/api/orders/" + orderId + "/track")
                        .header("Authorization", owner.bearer()))
                .andExpect(status().isOk())
                .andReturn();
        String sseBody = sseResult.getResponse().getContentAsString();
        assertThat(sseBody).contains("event:order_status").contains("ASSIGNED");
        assertThat(sseBody).contains("event:rider_location").contains("\"latitude\":12.97");
        assertThat(sseBody).contains("event:eta_update");

        // 8. Grounded AI support reports authoritative state across Postgres + Redis
        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", intruder.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"question\":\"Where is my order?\"}"))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/support/ask")
                        .header("Authorization", owner.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":\"" + orderId + "\",\"question\":\"Where is my order?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderStatus").value("ASSIGNED"))
                .andExpect(jsonPath("$.evidence.rider_location.available").value(true))
                .andExpect(jsonPath("$.answer", containsString("ASSIGNED")));

        // 9. Delivery releases rider capacity and completes assignment atomically
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", rider.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"PICKED_UP\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PICKED_UP"));
        mockMvc.perform(post("/api/orders/" + orderId + "/status")
                        .header("Authorization", rider.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"DELIVERED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"));

        assertThat(jdbc.queryForObject(
                "SELECT active_order_count FROM riders WHERE id = ?", Integer.class, UUID.fromString(riderId)))
                .isZero();
        assertThat(jdbc.queryForObject(
                "SELECT status FROM riders WHERE id = ?", String.class, UUID.fromString(riderId)))
                .isEqualTo("AVAILABLE");
        assertThat(jdbc.queryForObject(
                "SELECT status FROM rider_assignments WHERE order_id = ?", String.class, UUID.fromString(orderId)))
                .isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ? AND status = 'PENDING'",
                Integer.class, UUID.fromString(orderId))).isZero();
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

    private static String digits() {
        return String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits()) % 100_000_000L);
    }

    private record AuthToken(String token, String userId) {
        String bearer() {
            return "Bearer " + token;
        }
    }
}
