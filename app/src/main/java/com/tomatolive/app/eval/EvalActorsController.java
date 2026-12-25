package com.tomatolive.app.eval;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomatolive.auth.application.port.PasswordHasher;
import com.tomatolive.auth.application.port.TokenPort;
import com.tomatolive.auth.domain.model.Role;
import com.tomatolive.auth.domain.model.User;
import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.tracking.application.port.RiderLocationRepository;
import com.tomatolive.tracking.domain.model.RiderLocation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Evaluation-only test hook provisioning real actors (riders, restaurants, customers)
 * with authentic PostgreSQL records, BCrypt hashes, JWT access tokens, and initial Redis GEO pings.
 *
 * <p>Disabled by default. Registered ONLY when {@code EVAL_ACTORS_ENABLED=true}
 * ({@code tomatolive.eval.actors-enabled=true}). Never enable in ordinary production mode.
 */
@RestController
@ConditionalOnProperty(name = "tomatolive.eval.actors-enabled", havingValue = "true")
@Tag(name = "Evaluation Hooks", description = "Flag-gated actor provisioning for external evaluation")
public class EvalActorsController {

    private static final Logger LOG = LoggerFactory.getLogger(EvalActorsController.class);
    private static final int MAX_ACTORS_PER_GROUP = 500;

    private final JdbcTemplate jdbcTemplate;
    private final PasswordHasher passwordHasher;
    private final TokenPort tokenPort;
    private final RiderLocationRepository locationRepository;

    public EvalActorsController(JdbcTemplate jdbcTemplate,
                                PasswordHasher passwordHasher,
                                TokenPort tokenPort,
                                RiderLocationRepository locationRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.passwordHasher = passwordHasher;
        this.tokenPort = tokenPort;
        this.locationRepository = locationRepository;
    }

    @PostMapping("/api/eval/actors")
    @Transactional
    @Operation(summary = "Provision evaluation riders, restaurants, and customers near coordinates")
    public ResponseEntity<EvalActorsResponse> createActors(@Valid @RequestBody EvalActorsRequest request) {
        int riderCount = request.riders() == null ? 0 : request.riders();
        int restaurantCount = request.restaurants() == null ? 0 : request.restaurants();
        int customerCount = request.customers() == null ? 0 : request.customers();
        int capacity = request.riderCapacity() == null ? 2 : request.riderCapacity();
        double baseLat = request.near() != null ? request.near().lat() : 12.9716;
        double baseLng = request.near() != null ? request.near().lng() : 77.5946;

        String batchTag = UUID.randomUUID().toString().substring(0, 8);
        String passwordHash = passwordHasher.hash("EvalPass!" + batchTag);
        Instant now = Instant.now();
        Timestamp ts = Timestamp.from(now);

        List<EvalRider> riders = new ArrayList<>(riderCount);
        for (int i = 0; i < riderCount; i++) {
            String email = "eval-rider-" + batchTag + "-" + i + "@eval.local";
            UUID userId = insertUser(email, passwordHash, Role.RIDER, ts);
            UUID riderId = UUID.randomUUID();
            String phone = uniquePhone("71", batchTag, i);
            jdbcTemplate.update("""
                    INSERT INTO riders (id, user_id, full_name, phone_number, status,
                                        max_capacity, active_order_count, created_at, updated_at)
                    VALUES (?, ?, ?, ?, 'AVAILABLE', ?, 0, ?, ?)
                    """, riderId, userId, "Eval Rider " + i, phone, capacity, ts, ts);
            seedRiderLocation(riderId, baseLat + (i * 0.0005), baseLng + (i * 0.0005), now);
            String token = tokenPort.generateAccessToken(
                    new User(EntityId.of(userId), email, passwordHash, Role.RIDER, true, now, now));
            riders.add(new EvalRider(riderId.toString(), token, capacity));
        }

        List<EvalActor> restaurants = new ArrayList<>(restaurantCount);
        for (int i = 0; i < restaurantCount; i++) {
            String email = "eval-rest-" + batchTag + "-" + i + "@eval.local";
            UUID userId = insertUser(email, passwordHash, Role.RESTAURANT, ts);
            UUID restaurantId = UUID.randomUUID();
            String phone = uniquePhone("72", batchTag, i);
            jdbcTemplate.update("""
                    INSERT INTO restaurants (id, owner_user_id, name, address, phone_number, is_open,
                                             latitude, longitude, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, TRUE, ?, ?, ?, ?)
                    """, restaurantId, userId, "Eval Kitchen " + i, "Eval Street " + i, phone,
                    baseLat + (i * 0.0002), baseLng + (i * 0.0002), ts, ts);
            String token = tokenPort.generateAccessToken(
                    new User(EntityId.of(userId), email, passwordHash, Role.RESTAURANT, true, now, now));
            restaurants.add(new EvalActor(restaurantId.toString(), token));
        }

        List<EvalActor> customers = new ArrayList<>(customerCount);
        for (int i = 0; i < customerCount; i++) {
            String email = "eval-cust-" + batchTag + "-" + i + "@eval.local";
            UUID userId = insertUser(email, passwordHash, Role.CUSTOMER, ts);
            UUID customerId = UUID.randomUUID();
            String phone = uniquePhone("73", batchTag, i);
            jdbcTemplate.update("""
                    INSERT INTO customers (id, user_id, full_name, phone_number,
                                           default_delivery_address, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, customerId, userId, "Eval Customer " + i, phone, "Eval Road " + i, ts, ts);
            String token = tokenPort.generateAccessToken(
                    new User(EntityId.of(userId), email, passwordHash, Role.CUSTOMER, true, now, now));
            customers.add(new EvalActor(customerId.toString(), token));
        }

        return ResponseEntity.ok(new EvalActorsResponse(riders, restaurants, customers));
    }

    private UUID insertUser(String email, String passwordHash, Role role, Timestamp ts) {
        UUID userId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO users (id, email, password_hash, role, active, created_at, updated_at)
                VALUES (?, ?, ?, ?, TRUE, ?, ?)
                """, userId, email, passwordHash, role.name(), ts, ts);
        return userId;
    }

    private void seedRiderLocation(UUID riderId, double lat, double lng, Instant now) {
        try {
            locationRepository.upsertIfNewer(new RiderLocation(EntityId.of(riderId), lat, lng, now));
        } catch (RuntimeException ex) {
            LOG.warn("Could not seed initial Redis GEO location for eval rider {}: {}", riderId, ex.getMessage());
        }
    }

    private static String uniquePhone(String prefix, String batchTag, int index) {
        return prefix + batchTag + String.format("%04d", index);
    }

    /**
     * Request payload for {@code POST /api/eval/actors}.
     */
    public record EvalActorsRequest(
            @Min(0) @Max(MAX_ACTORS_PER_GROUP) Integer riders,
            @Min(0) @Max(MAX_ACTORS_PER_GROUP) Integer restaurants,
            @Min(0) @Max(MAX_ACTORS_PER_GROUP) Integer customers,
            @Valid NearLocation near,
            @JsonProperty("rider_capacity") @Min(1) @Max(10) Integer riderCapacity) {
    }

    /**
     * Anchor coordinates for generated evaluation actors.
     */
    public record NearLocation(
            @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double lat,
            @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double lng) {
    }

    /**
     * Exact evaluation actors response contract.
     */
    public record EvalActorsResponse(
            List<EvalRider> riders,
            List<EvalActor> restaurants,
            List<EvalActor> customers) {
    }

    /**
     * Evaluation rider summary containing ID, JWT token, and capacity.
     */
    public record EvalRider(String id, String token, int capacity) {
    }

    /**
     * Evaluation restaurant or customer summary containing ID and JWT token.
     */
    public record EvalActor(String id, String token) {
    }
}
