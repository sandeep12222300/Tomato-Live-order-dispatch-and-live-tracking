package com.tomatolive.app;

import com.tomatolive.payment.infrastructure.webhook.HmacWebhookSignatureVerifier;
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

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Security-focused integration tests for HMAC-verified payment webhooks.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:pay_test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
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
        "tomatolive.payment.webhook.secret=whsec_aiopen_r2_test",
        "tomatolive.payment.webhook.tolerance-seconds=300"
})
class PaymentWebhookIntegrationTest {

    @MockBean
    private RedisConnectionFactory redisConnectionFactory;

    @MockBean
    private ReactiveRedisConnectionFactory reactiveRedisConnectionFactory;

    private final MockMvc mockMvc;
    private final JdbcTemplate jdbc;
    private final HmacWebhookSignatureVerifier verifier;

    @Autowired
    PaymentWebhookIntegrationTest(MockMvc mockMvc,
                                  JdbcTemplate jdbc,
                                  HmacWebhookSignatureVerifier verifier) {
        this.mockMvc = mockMvc;
        this.jdbc = jdbc;
        this.verifier = verifier;
    }

    @Test
    void rejectsMissingForgedTamperedAndStaleWebhooks() throws Exception {
        byte[] body = ("{\"id\":\"evt_sec\",\"type\":\"payment.succeeded\","
                + "\"data\":{\"order_id\":\"" + UUID.randomUUID() + "\",\"amount\":499}}")
                .getBytes(StandardCharsets.UTF_8);

        // Missing header
        mockMvc.perform(post("/api/payments/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        // Forged signature
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", "t=" + Instant.now().getEpochSecond() + ",v1=0011223344")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        // Tampered raw body (extra space invalidates HMAC)
        String validSig = verifier.sign(Instant.now().getEpochSecond(), body);
        byte[] tampered = (" " + new String(body, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", validSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(tampered))
                .andExpect(status().isUnauthorized());

        // Stale timestamp
        String staleSig = verifier.sign(Instant.now().minusSeconds(600).getEpochSecond(), body);
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", staleSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void processesValidPaymentWithoutAutoAcceptingAndDeduplicatesReplays() throws Exception {
        UUID orderId = createPlacedOrder(new BigDecimal("499.00"));
        byte[] body = ("{\"id\":\"evt_ok_" + UUID.randomUUID()
                + "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"" + orderId + "\",\"amount\":499}}")
                .getBytes(StandardCharsets.UTF_8);
        String signature = verifier.sign(Instant.now().getEpochSecond(), body);

        // First delivery succeeds
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", signature)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("processed"));

        // Order payment_status is PAID, but status remains PLACED (restaurant acceptance is separate!)
        String orderStatus = jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, orderId);
        String paymentStatus = jdbc.queryForObject(
                "SELECT payment_status FROM orders WHERE id = ?", String.class, orderId);
        assertThat(orderStatus).isEqualTo("PLACED");
        assertThat(paymentStatus).isEqualTo("PAID");

        Integer capturedPayments = jdbc.queryForObject(
                "SELECT COUNT(*) FROM payments WHERE order_id = ? AND status = 'CAPTURED'", Integer.class, orderId);
        assertThat(capturedPayments).isEqualTo(1);

        // Replay returns 200 duplicate with no extra payment row
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", signature)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("duplicate"));

        Integer totalPayments = jdbc.queryForObject(
                "SELECT COUNT(*) FROM payments WHERE order_id = ?", Integer.class, orderId);
        assertThat(totalPayments).isEqualTo(1);
    }

    @Test
    void rejectsAmountMismatchRollsBackAndIgnoresUnknownEventTypes() throws Exception {
        UUID orderId = createPlacedOrder(new BigDecimal("499.00"));
        String mismatchEventId = "evt_mismatch_" + UUID.randomUUID();
        byte[] mismatchBody = ("{\"id\":\"" + mismatchEventId
                + "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"" + orderId + "\",\"amount\":100}}")
                .getBytes(StandardCharsets.UTF_8);

        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", verifier.sign(Instant.now().getEpochSecond(), mismatchBody))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mismatchBody))
                .andExpect(status().isUnprocessableEntity());

        // Rolled back: order still AWAITING_PAYMENT and event NOT persisted
        assertThat(jdbc.queryForObject("SELECT payment_status FROM orders WHERE id = ?", String.class, orderId))
                .isEqualTo("AWAITING_PAYMENT");
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM processed_webhooks WHERE external_event_id = ?",
                Integer.class, mismatchEventId)).isZero();

        // Unknown event type returns 200 ignored and is recorded for deduplication
        byte[] unknownBody = ("{\"id\":\"evt_unk_" + UUID.randomUUID()
                + "\",\"type\":\"charge.dispute.created\",\"data\":{\"order_id\":\"" + orderId + "\",\"amount\":499}}")
                .getBytes(StandardCharsets.UTF_8);
        mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", verifier.sign(Instant.now().getEpochSecond(), unknownBody))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(unknownBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ignored"));
    }

    @Test
    void handlesConcurrentDuplicateWebhooksSafely() throws Exception {
        UUID orderId = createPlacedOrder(new BigDecimal("499.00"));
        String eventId = "evt_race_" + UUID.randomUUID();
        byte[] body = ("{\"id\":\"" + eventId
                + "\",\"type\":\"payment.succeeded\",\"data\":{\"order_id\":\"" + orderId + "\",\"amount\":499}}")
                .getBytes(StandardCharsets.UTF_8);
        String signature = verifier.sign(Instant.now().getEpochSecond(), body);

        Callable<Integer> call = () -> mockMvc.perform(post("/api/payments/webhook")
                        .header("X-Signature", signature)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andReturn().getResponse().getStatus();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> results = pool.invokeAll(List.of(call, call));
            assertThat(results.get(0).get()).isEqualTo(200);
            assertThat(results.get(1).get()).isEqualTo(200);
        } finally {
            pool.shutdown();
        }

        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM payments WHERE order_id = ?", Integer.class, orderId)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM processed_webhooks WHERE external_event_id = ?",
                Integer.class, eventId)).isEqualTo(1);
    }

    private UUID createPlacedOrder(BigDecimal totalAmount) {
        UUID custUser = UUID.randomUUID();
        UUID ownerUser = UUID.randomUUID();
        UUID customerId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        UUID orderId = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());

        jdbc.update("INSERT INTO users (id, email, password_hash, role, active, created_at, updated_at) "
                        + "VALUES (?, ?, 'h', 'CUSTOMER', TRUE, ?, ?), (?, ?, 'h', 'RESTAURANT', TRUE, ?, ?)",
                custUser, "pc-" + custUser + "@example.com", now, now,
                ownerUser, "pr-" + ownerUser + "@example.com", now, now);
        jdbc.update("INSERT INTO customers (id, user_id, full_name, phone_number, created_at, updated_at) "
                + "VALUES (?, ?, 'Customer', ?, ?, ?)", customerId, custUser, "81" + Math.abs(custUser.hashCode()),
                now, now);
        jdbc.update("INSERT INTO restaurants (id, owner_user_id, name, address, phone_number, is_open, "
                + "created_at, updated_at) VALUES (?, ?, 'Kitchen', 'Addr', '9000', TRUE, ?, ?)",
                restaurantId, ownerUser, now, now);
        jdbc.update("INSERT INTO orders (id, customer_id, restaurant_id, status, payment_status, delivery_address, "
                        + "currency, subtotal_amount, delivery_fee, tax_amount, total_amount, placed_at, "
                        + "created_at, updated_at) VALUES (?, ?, ?, 'PLACED', 'AWAITING_PAYMENT', 'Addr', 'INR', "
                        + "?, 0.00, 0.00, ?, ?, ?, ?)",
                orderId, customerId, restaurantId, totalAmount, totalAmount, now, now, now);
        return orderId;
    }
}
