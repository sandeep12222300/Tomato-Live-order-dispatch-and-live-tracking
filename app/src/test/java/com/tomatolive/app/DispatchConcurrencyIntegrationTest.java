package com.tomatolive.app;

import com.tomatolive.app.dispatch.DispatchEngineService;
import com.tomatolive.app.dispatch.OfferAcceptanceService;
import com.tomatolive.app.dispatch.OrderAssignmentSyncJdbcAdapter;
import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.DuplicateResourceException;
import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.dispatch.domain.model.DispatchOffer;
import com.tomatolive.order.domain.model.OrderStatus;
import com.tomatolive.tracking.application.port.NearbyRiderFinder;
import com.tomatolive.tracking.application.port.NearbyRiderFinder.NearbyRider;
import com.tomatolive.tracking.application.port.RiderLocationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

/**
 * Real PostgreSQL 16 concurrency integration tests using independent transactions and threads.
 */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class DispatchConcurrencyIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @MockBean
    private RedisConnectionFactory redisConnectionFactory;

    @MockBean
    private ReactiveRedisConnectionFactory reactiveRedisConnectionFactory;

    @MockBean
    private NearbyRiderFinder nearbyRiderFinder;

    @MockBean
    private RiderLocationRepository riderLocationRepository;

    private final JdbcTemplate jdbc;
    private final OfferAcceptanceService acceptanceService;
    private final DispatchEngineService dispatchEngineService;
    private final OrderAssignmentSyncJdbcAdapter assignmentSyncAdapter;

    @Autowired
    DispatchConcurrencyIntegrationTest(JdbcTemplate jdbc,
                                       OfferAcceptanceService acceptanceService,
                                       DispatchEngineService dispatchEngineService,
                                       OrderAssignmentSyncJdbcAdapter assignmentSyncAdapter) {
        this.jdbc = jdbc;
        this.acceptanceService = acceptanceService;
        this.dispatchEngineService = dispatchEngineService;
        this.assignmentSyncAdapter = assignmentSyncAdapter;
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
        registry.add("tomatolive.security.jwt.secret", () -> "dispatch-test-secret-key-at-least-32-chars");
        registry.add("tomatolive.security.jwt.ttl-seconds", () -> "3600");
        registry.add("tomatolive.payment.webhook.secret", () -> "whsec_test_secret");
        registry.add("tomatolive.dispatch.outbox-poll-ms", () -> "600000");
        registry.add("tomatolive.dispatch.stream-poll-ms", () -> "600000");
        registry.add("tomatolive.dispatch.recovery-interval-ms", () -> "600000");
        registry.add("tomatolive.dispatch.expiration-sweep-ms", () -> "600000");
    }

    @Test
    void concurrentAcceptancesForSameOrderProduceExactlyOneAssignment() throws Exception {
        Fixture f = createFixture();
        UUID orderId = insertReadyOrder(f.customerId(), f.restaurantId());
        RiderRef r1 = insertRider("AVAILABLE", 2);
        RiderRef r2 = insertRider("AVAILABLE", 2);

        UUID offer1 = insertOffer(orderId, r1.riderId(), 30);
        UUID offer2 = insertOffer(orderId, r2.riderId(), 30);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger wins = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> f1 = pool.submit(() -> runAccept(ready, start, r1, offer1, wins, conflicts));
            Future<?> f2 = pool.submit(() -> runAccept(ready, start, r2, offer2, wins, conflicts));
            ready.await();
            start.countDown();
            f1.get();
            f2.get();
        } finally {
            pool.shutdown();
        }

        assertThat(wins.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM rider_assignments WHERE order_id = ?", Integer.class, orderId))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT status FROM orders WHERE id = ?", String.class, orderId))
                .isEqualTo("ASSIGNED");
    }

    @Test
    void riderCapacityCannotBeExceededUnderConcurrentAcceptances() throws Exception {
        Fixture f = createFixture();
        UUID order1 = insertReadyOrder(f.customerId(), f.restaurantId());
        UUID order2 = insertReadyOrder(f.customerId(), f.restaurantId());
        RiderRef rider = insertRider("AVAILABLE", 1);

        UUID offer1 = insertOffer(order1, rider.riderId(), 30);
        UUID offer2 = insertOffer(order2, rider.riderId(), 30);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger wins = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> f1 = pool.submit(() -> runAccept(ready, start, rider, offer1, wins, conflicts));
            Future<?> f2 = pool.submit(() -> runAccept(ready, start, rider, offer2, wins, conflicts));
            ready.await();
            start.countDown();
            f1.get();
            f2.get();
        } finally {
            pool.shutdown();
        }

        assertThat(wins.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM rider_assignments WHERE rider_id = ? AND status = 'ACTIVE'",
                Integer.class, rider.riderId())).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT active_order_count FROM riders WHERE id = ?", Integer.class, rider.riderId()))
                .isEqualTo(1);
    }

    @Test
    void expiredOfferReturnsConflictAndExpirationMovesToNextCandidate() {
        Fixture f = createFixture();
        UUID orderId = insertReadyOrder(f.customerId(), f.restaurantId());
        RiderRef near = insertRider("AVAILABLE", 2);
        RiderRef next = insertRider("AVAILABLE", 2);

        UUID expiredOffer = insertOffer(orderId, near.riderId(), -5);

        // Wrong rider cannot accept someone else's offer
        assertThatThrownBy(() -> acceptanceService.acceptOffer(next.riderId(), expiredOffer, next.userId()))
                .isInstanceOf(AccessDeniedException.class);

        // Accepting after expiration returns conflict (mapped to 409)
        assertThatThrownBy(() -> acceptanceService.acceptOffer(near.riderId(), expiredOffer, near.userId()))
                .isInstanceOf(DuplicateResourceException.class);

        when(nearbyRiderFinder.findNearby(anyDouble(), anyDouble(), anyDouble(), anyInt()))
                .thenReturn(List.of(
                        new NearbyRider(EntityId.of(near.riderId()), 12.97, 77.59, 0.5, Instant.now()),
                        new NearbyRider(EntityId.of(next.riderId()), 12.98, 77.60, 1.5, Instant.now())));

        dispatchEngineService.expireAndRedispatch();

        assertThat(jdbc.queryForObject(
                "SELECT status FROM dispatch_offers WHERE id = ?", String.class, expiredOffer))
                .isEqualTo("EXPIRED");
        Optional<DispatchOffer> active = dispatchEngineService.dispatchOrder(EntityId.of(orderId));
        assertThat(active).isEmpty(); // already has pending offer for next rider
        assertThat(jdbc.queryForObject(
                "SELECT rider_id FROM dispatch_offers WHERE order_id = ? AND status = 'PENDING'",
                UUID.class, orderId)).isEqualTo(next.riderId());
    }

    @Test
    void fiftySimultaneousAcceptancesForSameOrderProduceExactlyOneWinner() throws Exception {
        Fixture f = createFixture();
        UUID orderId = insertReadyOrder(f.customerId(), f.restaurantId());
        int contenders = 50;
        List<RiderRef> riders = new java.util.ArrayList<>(contenders);
        List<UUID> offers = new java.util.ArrayList<>(contenders);
        for (int i = 0; i < contenders; i++) {
            RiderRef rider = insertRider("AVAILABLE", 2);
            riders.add(rider);
            offers.add(insertOffer(orderId, rider.riderId(), 60));
        }

        CountDownLatch ready = new CountDownLatch(contenders);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger wins = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();

        ExecutorService pool = Executors.newFixedThreadPool(contenders);
        try {
            List<Future<?>> futures = new java.util.ArrayList<>(contenders);
            for (int i = 0; i < contenders; i++) {
                final RiderRef r = riders.get(i);
                final UUID offerId = offers.get(i);
                futures.add(pool.submit(() -> runAccept(ready, start, r, offerId, wins, conflicts)));
            }
            ready.await();
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            pool.shutdown();
        }

        assertThat(wins.get()).isEqualTo(1);
        assertThat(conflicts.get()).isEqualTo(contenders - 1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM rider_assignments WHERE order_id = ? AND status IN ('ACTIVE', 'PICKED_UP')",
                Integer.class, orderId)).isEqualTo(1);
    }

    @Test
    void riderCapacityStrictlyRespectedAcrossTwentyConcurrentOrdersAndReleasedOnDelivery() throws Exception {
        Fixture f = createFixture();
        int maxCapacity = 3;
        int orderCount = 20;
        RiderRef rider = insertRider("AVAILABLE", maxCapacity);
        List<UUID> orders = new java.util.ArrayList<>(orderCount);
        List<UUID> offers = new java.util.ArrayList<>(orderCount);
        for (int i = 0; i < orderCount; i++) {
            UUID orderId = insertReadyOrder(f.customerId(), f.restaurantId());
            orders.add(orderId);
            offers.add(insertOffer(orderId, rider.riderId(), 60));
        }

        CountDownLatch ready = new CountDownLatch(orderCount);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger wins = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();

        ExecutorService pool = Executors.newFixedThreadPool(orderCount);
        try {
            List<Future<?>> futures = new java.util.ArrayList<>(orderCount);
            for (int i = 0; i < orderCount; i++) {
                final UUID offerId = offers.get(i);
                futures.add(pool.submit(() -> runAccept(ready, start, rider, offerId, wins, conflicts)));
            }
            ready.await();
            start.countDown();
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            pool.shutdown();
        }

        assertThat(wins.get()).isEqualTo(maxCapacity);
        assertThat(conflicts.get()).isEqualTo(orderCount - maxCapacity);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM rider_assignments WHERE rider_id = ? AND status IN ('ACTIVE', 'PICKED_UP')",
                Integer.class, rider.riderId())).isEqualTo(maxCapacity);
        assertThat(jdbc.queryForObject(
                "SELECT status FROM riders WHERE id = ?", String.class, rider.riderId()))
                .isEqualTo("ON_DELIVERY");

        // Completing one active delivery must release rider capacity and return rider to AVAILABLE
        UUID assignedOrderId = jdbc.queryForObject(
                "SELECT order_id FROM rider_assignments WHERE rider_id = ? AND status = 'ACTIVE' LIMIT 1",
                UUID.class, rider.riderId());
        assignmentSyncAdapter.onOrderStatusChanged(EntityId.of(assignedOrderId), OrderStatus.DELIVERED, Instant.now());

        assertThat(jdbc.queryForObject(
                "SELECT active_order_count FROM riders WHERE id = ?", Integer.class, rider.riderId()))
                .isEqualTo(maxCapacity - 1);
        assertThat(jdbc.queryForObject(
                "SELECT status FROM riders WHERE id = ?", String.class, rider.riderId()))
                .isEqualTo("AVAILABLE");

        // Retry sweeper picks up a waiting READY order with no pending offer
        UUID waitingOrder = insertReadyOrder(f.customerId(), f.restaurantId());
        when(nearbyRiderFinder.findNearby(anyDouble(), anyDouble(), anyDouble(), anyInt()))
                .thenReturn(List.of(new NearbyRider(EntityId.of(rider.riderId()), 12.97, 77.59, 0.4, Instant.now())));
        int retriedOffers = dispatchEngineService.redispatchUnassignedReadyOrders(10);
        assertThat(retriedOffers).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM dispatch_offers WHERE order_id = ? AND status = 'PENDING'",
                Integer.class, waitingOrder)).isEqualTo(1);
    }

    private void runAccept(CountDownLatch ready,
                           CountDownLatch start,
                           RiderRef rider,
                           UUID offerId,
                           AtomicInteger wins,
                           AtomicInteger conflicts) {
        ready.countDown();
        try {
            start.await();
            acceptanceService.acceptOffer(rider.riderId(), offerId, rider.userId());
            wins.incrementAndGet();
        } catch (DuplicateResourceException ex) {
            conflicts.incrementAndGet();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private Fixture createFixture() {
        UUID custUser = insertUser("CUSTOMER");
        UUID ownerUser = insertUser("RESTAURANT");
        UUID customerId = UUID.randomUUID();
        UUID restaurantId = UUID.randomUUID();
        jdbc.update("INSERT INTO customers (id, user_id, full_name, phone_number) VALUES (?, ?, 'Cust', ?)",
                customerId, custUser, "61" + Math.abs(custUser.hashCode()));
        jdbc.update("INSERT INTO restaurants (id, owner_user_id, name, address, phone_number, is_open, "
                        + "latitude, longitude) VALUES (?, ?, 'Rest', 'Addr', '6000', TRUE, 12.9716, 77.5946)",
                restaurantId, ownerUser);
        return new Fixture(customerId, restaurantId);
    }

    private UUID insertUser(String role) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO users (id, email, password_hash, role) VALUES (?, ?, 'h', ?)",
                id, role.toLowerCase() + "-" + id + "@example.com", role);
        return id;
    }

    private RiderRef insertRider(String status, int maxCapacity) {
        UUID userId = insertUser("RIDER");
        UUID riderId = UUID.randomUUID();
        jdbc.update("INSERT INTO riders (id, user_id, full_name, phone_number, status, max_capacity, "
                        + "active_order_count) VALUES (?, ?, 'Rider', ?, ?, ?, 0)",
                riderId, userId, "62" + Math.abs(riderId.hashCode()), status, maxCapacity);
        return new RiderRef(riderId, userId);
    }

    private UUID insertReadyOrder(UUID customerId, UUID restaurantId) {
        UUID id = UUID.randomUUID();
        jdbc.update("INSERT INTO orders (id, customer_id, restaurant_id, status, payment_status, "
                        + "delivery_address, currency, subtotal_amount, delivery_fee, tax_amount, total_amount) "
                        + "VALUES (?, ?, ?, 'READY', 'AWAITING_PAYMENT', 'Addr', 'INR', 100.00, 0.00, 0.00, 100.00)",
                id, customerId, restaurantId);
        return id;
    }

    private UUID insertOffer(UUID orderId, UUID riderId, long ttlSecondsOffset) {
        UUID id = UUID.randomUUID();
        Timestamp dbNow = jdbc.queryForObject("SELECT CURRENT_TIMESTAMP", Timestamp.class);
        Instant base = dbNow.toInstant();
        jdbc.update("INSERT INTO dispatch_offers (id, order_id, rider_id, status, offered_at, expires_at) "
                        + "VALUES (?, ?, ?, 'PENDING', ?, ?)",
                id, orderId, riderId,
                Timestamp.from(base.minusSeconds(10)),
                Timestamp.from(base.plusSeconds(ttlSecondsOffset)));
        return id;
    }

    private record Fixture(UUID customerId, UUID restaurantId) {
    }

    private record RiderRef(UUID riderId, UUID userId) {
    }
}
