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

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Verifies role-scoped dashboard query endpoints ({@code /me}, restaurants, orders, assignments)
 * and CORS preflight headers for local frontend integration.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:dashboard_query_test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "management.health.redis.enabled=false",
        "tomatolive.tracking.pubsub.enabled=false",
        "tomatolive.security.jwt.secret=dashboard-query-secret-key-at-least-32-chars",
        "tomatolive.security.jwt.ttl-seconds=3600",
        "tomatolive.payment.webhook.secret=whsec_test_secret"
})
class DashboardQueryIntegrationTest {

    @MockBean
    private RedisConnectionFactory redisConnectionFactory;

    @MockBean
    private ReactiveRedisConnectionFactory reactiveRedisConnectionFactory;

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbc;

    @Autowired
    DashboardQueryIntegrationTest(MockMvc mockMvc, ObjectMapper objectMapper, JdbcTemplate jdbc) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.jdbc = jdbc;
    }

    @Test
    void supportsProfilesOpenRestaurantsScopedOrdersAssignmentsAndCors() throws Exception {
        AuthToken cust = register("dq-cust-" + UUID.randomUUID() + "@example.com", "CUSTOMER");
        AuthToken otherCust = register("dq-other-" + UUID.randomUUID() + "@example.com", "CUSTOMER");
        AuthToken rest = register("dq-rest-" + UUID.randomUUID() + "@example.com", "RESTAURANT");
        AuthToken rider = register("dq-rider-" + UUID.randomUUID() + "@example.com", "RIDER");
        AuthToken otherRider = register("dq-rider2-" + UUID.randomUUID() + "@example.com", "RIDER");

        // CORS preflight for local Vite dev server
        mockMvc.perform(options("/api/orders")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "Authorization,Content-Type"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"));

        // Onboard & fetch /me profiles
        mockMvc.perform(post("/api/customers")
                        .header("Authorization", cust.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Asha\",\"phoneNumber\":\"91" + digits() + "\"}"))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/customers/me").header("Authorization", cust.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Asha"));

        MvcResult restCreate = mockMvc.perform(post("/api/restaurants")
                        .header("Authorization", rest.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Spice House\",\"address\":\"Indiranagar\",\"phoneNumber\":\"92"
                                + digits() + "\",\"latitude\":12.97,\"longitude\":77.60,\"open\":true}"))
                .andExpect(status().isCreated())
                .andReturn();
        String restId = objectMapper.readTree(restCreate.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(get("/api/restaurants/me").header("Authorization", rest.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Spice House"));

        mockMvc.perform(get("/api/restaurants").header("Authorization", cust.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(restId));

        MvcResult riderCreate = mockMvc.perform(post("/api/riders")
                        .header("Authorization", rider.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Vikram\",\"phoneNumber\":\"93" + digits() + "\",\"maxCapacity\":2}"))
                .andExpect(status().isCreated())
                .andReturn();
        String riderId = objectMapper.readTree(riderCreate.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(get("/api/riders/me").header("Authorization", rider.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(riderId))
                .andExpect(jsonPath("$.maxCapacity").value(2));

        // Create order and verify strict role scoping on GET /api/orders
        MvcResult ordRes = mockMvc.perform(post("/api/orders")
                        .header("Authorization", cust.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"restaurantId\":\"" + restId + "\",\"deliveryAddress\":\"12 MG Road\","
                                + "\"items\":[{\"menuItemId\":\"m1\",\"name\":\"Dosa\",\"quantity\":1,"
                                + "\"unitPrice\":100}]}"))
                .andExpect(status().isCreated())
                .andReturn();
        String orderId = objectMapper.readTree(ordRes.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(get("/api/orders").header("Authorization", cust.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(orderId));
        mockMvc.perform(get("/api/orders").header("Authorization", otherCust.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
        mockMvc.perform(get("/api/orders").header("Authorization", rest.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].restaurantName").value("Spice House"));

        // Seed assignment and verify GET /api/riders/{id}/assignments ownership
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO rider_assignments (id, order_id, rider_id, status, assigned_at, "
                        + "created_at, updated_at) VALUES (?, ?, ?, 'ACTIVE', ?, ?, ?)",
                UUID.randomUUID(), UUID.fromString(orderId), UUID.fromString(riderId), now, now, now);

        mockMvc.perform(get("/api/riders/" + riderId + "/assignments").header("Authorization", rider.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].orderId").value(orderId));
        mockMvc.perform(get("/api/riders/" + riderId + "/assignments").header("Authorization", otherRider.bearer()))
                .andExpect(status().isForbidden());
    }

    private AuthToken register(String email, String role) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"StrongPass1!\",\"role\":\""
                                + role + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());
        return new AuthToken(json.get("accessToken").asText());
    }

    private static String digits() {
        return String.valueOf(Math.abs(UUID.randomUUID().getMostSignificantBits()) % 100_000_000L);
    }

    private record AuthToken(String token) {
        String bearer() {
            return "Bearer " + token;
        }
    }
}
