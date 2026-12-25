package com.tomatolive.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.app.security.OwnershipAuthorizationService;
import com.tomatolive.auth.domain.model.Role;
import com.tomatolive.auth.domain.model.User;
import com.tomatolive.auth.infrastructure.security.JwtTokenAdapter;
import com.tomatolive.common.domain.model.EntityId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end authentication, RBAC, ownership, and token-handling integration tests for all roles.
 */
@SpringBootTest(classes = {TomatoLiveApplication.class, AuthSecurityIntegrationTest.TestSecurityEndpointsConfig.class})
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:sec_test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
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
class AuthSecurityIntegrationTest {

    private static final String JWT_SECRET = "test-secret-key-that-is-long-enough-for-hmac-256";
    private static final String JWT_ISSUER = "tomatolive";

    @MockBean
    private RedisConnectionFactory redisConnectionFactory;

    @MockBean
    private ReactiveRedisConnectionFactory reactiveRedisConnectionFactory;

    private final MockMvc mockMvc;
    private final ObjectMapper objectMapper;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;

    @Autowired
    AuthSecurityIntegrationTest(MockMvc mockMvc,
                                ObjectMapper objectMapper,
                                JdbcTemplate jdbc,
                                PasswordEncoder passwordEncoder) {
        this.mockMvc = mockMvc;
        this.objectMapper = objectMapper;
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
    }

    @Test
    void registersWithBcryptLogsInAndPreventsAdminEscalation() throws Exception {
        String email = "cust-" + UUID.randomUUID() + "@example.com";
        AuthToken customer = register(email, "StrongPass1!", "CUSTOMER");

        String storedHash = jdbc.queryForObject(
                "SELECT password_hash FROM users WHERE email = ?", String.class, email);
        assertThat(storedHash).startsWith("$2").isNotEqualTo("StrongPass1!");

        // Login succeeds with valid password and fails with invalid password
        AuthToken loggedIn = login(email, "StrongPass1!");
        assertThat(loggedIn.userId()).isEqualTo(customer.userId());

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"WrongPass!\"}"))
                .andExpect(status().isUnauthorized());

        // Duplicate registration returns 409
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"StrongPass1!\",\"role\":\"CUSTOMER\"}"))
                .andExpect(status().isConflict());

        // Privilege escalation to ADMIN blocked with 403
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"evil-" + UUID.randomUUID()
                                + "@example.com\",\"password\":\"StrongPass1!\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsInvalidAndExpiredTokensWith401ProblemDetail() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer not-a-real-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("https://tomatolive.com/errors/unauthorized"));

        Instant past = Instant.now().minusSeconds(7200);
        JwtTokenAdapter expiredAdapter = new JwtTokenAdapter(
                JWT_SECRET, 60L, JWT_ISSUER, Clock.fixed(past, ZoneOffset.UTC));
        User user = new User(EntityId.generate(), "exp@example.com", "hash", Role.CUSTOMER, true, past, past);
        String expiredToken = expiredAdapter.generateAccessToken(user);

        mockMvc.perform(get("/api/v1/auth/me")
                        .header("Authorization", "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.type").value("https://tomatolive.com/errors/token-expired"));
    }

    @Test
    void enforcesRoleBasedAuthorizationMatrixForAllFourRoles() throws Exception {
        AuthToken customer = register("c-" + UUID.randomUUID() + "@example.com", "StrongPass1!", "CUSTOMER");
        AuthToken restaurant = register("r-" + UUID.randomUUID() + "@example.com", "StrongPass1!", "RESTAURANT");
        AuthToken rider = register("d-" + UUID.randomUUID() + "@example.com", "StrongPass1!", "RIDER");
        AuthToken admin = provisionAndLoginAdmin("admin-" + UUID.randomUUID() + "@example.com", "AdminPass1!");

        // CUSTOMER
        mockMvc.perform(get("/api/v1/customers/" + customer.userId()).header("Authorization", customer.bearer()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/restaurants").header("Authorization", customer.bearer()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/admin/stats").header("Authorization", customer.bearer()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/dispatch/orders/1").header("Authorization", customer.bearer()))
                .andExpect(status().isForbidden());

        // RESTAURANT
        mockMvc.perform(get("/api/v1/restaurants").header("Authorization", restaurant.bearer()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/orders/" + UUID.randomUUID()).header("Authorization", restaurant.bearer()))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/admin/stats").header("Authorization", restaurant.bearer()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/riders/available").header("Authorization", restaurant.bearer()))
                .andExpect(status().isForbidden());

        // RIDER
        mockMvc.perform(get("/api/v1/riders/available").header("Authorization", rider.bearer()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/dispatch/orders/1").header("Authorization", rider.bearer()))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/admin/stats").header("Authorization", rider.bearer()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/customers/1").header("Authorization", rider.bearer()))
                .andExpect(status().isForbidden());

        // ADMIN
        mockMvc.perform(get("/api/v1/admin/stats").header("Authorization", admin.bearer()))
                .andExpect(status().isNoContent());
    }

    @Test
    void enforcesOwnershipAndUsesJwtIdentityOverClientBody() throws Exception {
        AuthToken custA = register("ca-" + UUID.randomUUID() + "@example.com", "StrongPass1!", "CUSTOMER");
        AuthToken custB = register("cb-" + UUID.randomUUID() + "@example.com", "StrongPass1!", "CUSTOMER");
        AuthToken restA = register("ra-" + UUID.randomUUID() + "@example.com", "StrongPass1!", "RESTAURANT");
        AuthToken restB = register("rb-" + UUID.randomUUID() + "@example.com", "StrongPass1!", "RESTAURANT");
        AuthToken riderA = register("da-" + UUID.randomUUID() + "@example.com", "StrongPass1!", "RIDER");
        AuthToken riderB = register("db-" + UUID.randomUUID() + "@example.com", "StrongPass1!", "RIDER");
        AuthToken admin = provisionAndLoginAdmin("adm2-" + UUID.randomUUID() + "@example.com", "AdminPass1!");

        UUID customerIdA = insertCustomer(UUID.fromString(custA.userId()), "91" + Math.abs(custA.userId().hashCode()));
        UUID restaurantIdA = insertRestaurant(UUID.fromString(restA.userId()));
        UUID riderIdA = insertRider(UUID.fromString(riderA.userId()), "92" + Math.abs(riderA.userId().hashCode()));

        UUID orderId = insertOrder(customerIdA, restaurantIdA);
        UUID offerId = insertOffer(orderId, riderIdA);
        UUID assignmentId = insertAssignment(orderId, riderIdA);

        // Customer ownership
        mockMvc.perform(get("/api/test-auth/orders/" + orderId).header("Authorization", custA.bearer()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/test-auth/orders/" + orderId).header("Authorization", custB.bearer()))
                .andExpect(status().isForbidden());

        // Restaurant ownership
        mockMvc.perform(get("/api/test-auth/orders/" + orderId).header("Authorization", restA.bearer()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/test-auth/orders/" + orderId).header("Authorization", restB.bearer()))
                .andExpect(status().isForbidden());

        // Rider offer & assignment ownership
        mockMvc.perform(get("/api/test-auth/offers/" + offerId).header("Authorization", riderA.bearer()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/test-auth/offers/" + offerId).header("Authorization", riderB.bearer()))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/test-auth/assignments/" + assignmentId).header("Authorization", riderA.bearer()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/test-auth/assignments/" + assignmentId).header("Authorization", riderB.bearer()))
                .andExpect(status().isForbidden());

        // Admin override
        mockMvc.perform(get("/api/test-auth/orders/" + orderId).header("Authorization", admin.bearer()))
                .andExpect(status().isOk());

        // Spoofed riderUserId in request body is ignored; JWT identity wins
        String spoofedId = UUID.randomUUID().toString();
        mockMvc.perform(post("/api/test-auth/rider-identity")
                        .header("Authorization", riderA.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"riderUserId\":\"" + spoofedId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticatedRiderUserId").value(riderA.userId()));

        // /me returns JWT identity even if client supplies ?userId=...
        mockMvc.perform(get("/api/v1/auth/me")
                        .param("userId", spoofedId)
                        .header("Authorization", custA.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(custA.userId()));
    }

    private AuthToken register(String email, String password, String role) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\""
                                + password + "\",\"role\":\"" + role + "\"}"))
                .andExpect(status().isCreated())
                .andReturn();
        return parseAuthToken(result);
    }

    private AuthToken login(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return parseAuthToken(result);
    }

    private AuthToken provisionAndLoginAdmin(String email, String password) throws Exception {
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO users (id, email, password_hash, role, active, created_at, updated_at) "
                        + "VALUES (?, ?, ?, 'ADMIN', TRUE, ?, ?)",
                UUID.randomUUID(), email, passwordEncoder.encode(password), now, now);
        return login(email, password);
    }

    private AuthToken parseAuthToken(MvcResult result) throws Exception {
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
                + "created_at, updated_at) VALUES (?, ?, 'Kitchen', 'Addr', '9000', TRUE, ?, ?)",
                id, ownerUserId, now, now);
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

    private UUID insertOrder(UUID customerId, UUID restaurantId) {
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO orders (id, customer_id, restaurant_id, status, payment_status, delivery_address, "
                + "currency, subtotal_amount, delivery_fee, tax_amount, total_amount, placed_at, created_at, "
                + "updated_at) VALUES (?, ?, ?, 'PLACED', 'AWAITING_PAYMENT', 'Addr', 'INR', ?, ?, ?, ?, ?, ?, ?)",
                id, customerId, restaurantId,
                new BigDecimal("100.00"), new BigDecimal("20.00"),
                new BigDecimal("5.00"), new BigDecimal("125.00"),
                now, now, now);
        return id;
    }

    private UUID insertOffer(UUID orderId, UUID riderId) {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        jdbc.update("INSERT INTO dispatch_offers (id, order_id, rider_id, status, offered_at, expires_at, "
                + "created_at, updated_at) VALUES (?, ?, ?, 'PENDING', ?, ?, ?, ?)",
                id, orderId, riderId,
                Timestamp.from(now), Timestamp.from(now.plusSeconds(60)),
                Timestamp.from(now), Timestamp.from(now));
        return id;
    }

    private UUID insertAssignment(UUID orderId, UUID riderId) {
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO rider_assignments (id, order_id, rider_id, status, assigned_at, "
                + "created_at, updated_at) VALUES (?, ?, ?, 'ACTIVE', ?, ?, ?)",
                id, orderId, riderId, now, now, now);
        return id;
    }

    private record AuthToken(String token, String userId) {
        String bearer() {
            return "Bearer " + token;
        }
    }

    @TestConfiguration
    static class TestSecurityEndpointsConfig {

        @RestController
        @RequestMapping("/api/test-auth")
        static class TestOwnershipController {

            private final OwnershipAuthorizationService ownershipGuard;

            TestOwnershipController(OwnershipAuthorizationService ownershipGuard) {
                this.ownershipGuard = ownershipGuard;
            }

            @GetMapping("/orders/{orderId}")
            @PreAuthorize("@ownershipGuard.canAccessOrder(authentication, #orderId)")
            ResponseEntity<Void> getOrder(@PathVariable UUID orderId) {
                return ResponseEntity.ok().build();
            }

            @GetMapping("/offers/{offerId}")
            @PreAuthorize("@ownershipGuard.canAccessOffer(authentication, #offerId)")
            ResponseEntity<Void> getOffer(@PathVariable UUID offerId) {
                return ResponseEntity.ok().build();
            }

            @GetMapping("/assignments/{assignmentId}")
            @PreAuthorize("@ownershipGuard.canAccessAssignment(authentication, #assignmentId)")
            ResponseEntity<Void> getAssignment(@PathVariable UUID assignmentId) {
                return ResponseEntity.ok().build();
            }

            @PostMapping("/rider-identity")
            @PreAuthorize("hasRole('RIDER')")
            ResponseEntity<RiderIdentityEcho> echoRiderIdentity(
                    @RequestBody SpoofedBody body,
                    Authentication authentication) {
                UUID jwtRiderUserId = ownershipGuard.requireRiderUserId(authentication);
                return ResponseEntity.ok(new RiderIdentityEcho(jwtRiderUserId.toString()));
            }

            record SpoofedBody(String riderUserId) {
            }

            record RiderIdentityEcho(String authenticatedRiderUserId) {
            }
        }
    }
}
