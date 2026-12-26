package com.tomatolive.app.onboarding;

import com.tomatolive.auth.domain.model.AuthenticatedUser;
import com.tomatolive.auth.domain.model.Role;
import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.DuplicateResourceException;
import com.tomatolive.common.domain.exception.UnauthorizedException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

/**
 * Authenticated profile onboarding endpoints for customers, restaurants, and riders.
 * Derives user identity strictly from the verified JWT — never from client-supplied user IDs.
 */
@RestController
@Tag(name = "Onboarding", description = "Authenticated customer, restaurant, and rider profile creation")
public class OnboardingController {

    private final JdbcTemplate jdbcTemplate;

    public OnboardingController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostMapping("/api/customers")
    @Operation(summary = "Create the authenticated customer's profile")
    public ResponseEntity<CustomerProfileResponse> createCustomer(
            @Valid @RequestBody CreateCustomerRequest request) {
        AuthenticatedUser caller = requireRole(Role.CUSTOMER);
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        try {
            jdbcTemplate.update("""
                    INSERT INTO customers (id, user_id, full_name, phone_number,
                                           default_delivery_address, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    id, caller.userId().value(), request.fullName().trim(), request.phoneNumber().trim(),
                    request.defaultDeliveryAddress(), now, now);
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateResourceException("Customer profile or phone number already exists");
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(new CustomerProfileResponse(
                id.toString(), caller.userId().toString(),
                request.fullName().trim(), request.phoneNumber().trim()));
    }

    @PostMapping("/api/restaurants")
    @Operation(summary = "Create a restaurant owned by the authenticated restaurant user")
    public ResponseEntity<RestaurantProfileResponse> createRestaurant(
            @Valid @RequestBody CreateRestaurantRequest request) {
        AuthenticatedUser caller = requireAnyRole(Role.RESTAURANT, Role.ADMIN);
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        boolean isOpen = request.open() == null || request.open();
        try {
            jdbcTemplate.update("""
                    INSERT INTO restaurants (id, owner_user_id, name, address, phone_number, is_open,
                                             latitude, longitude, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    id, caller.userId().value(), request.name().trim(), request.address().trim(),
                    request.phoneNumber().trim(), isOpen, request.latitude(), request.longitude(), now, now);
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateResourceException("Restaurant profile could not be created due to a conflict");
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(new RestaurantProfileResponse(
                id.toString(), caller.userId().toString(), request.name().trim(),
                request.latitude(), request.longitude(), isOpen));
    }

    @PostMapping("/api/riders")
    @Operation(summary = "Create the authenticated rider's profile with validated capacity")
    public ResponseEntity<RiderProfileResponse> createRider(
            @Valid @RequestBody CreateRiderRequest request) {
        AuthenticatedUser caller = requireRole(Role.RIDER);
        UUID id = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        int capacity = request.maxCapacity() == null ? 2 : request.maxCapacity();
        try {
            jdbcTemplate.update("""
                    INSERT INTO riders (id, user_id, full_name, phone_number, status,
                                        max_capacity, active_order_count, created_at, updated_at)
                    VALUES (?, ?, ?, ?, 'AVAILABLE', ?, 0, ?, ?)
                    """,
                    id, caller.userId().value(), request.fullName().trim(), request.phoneNumber().trim(),
                    capacity, now, now);
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateResourceException("Rider profile or phone number already exists");
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(new RiderProfileResponse(
                id.toString(), caller.userId().toString(), request.fullName().trim(),
                request.phoneNumber().trim(), "AVAILABLE", capacity, 0));
    }

    private static AuthenticatedUser requireRole(Role required) {
        AuthenticatedUser caller = requireCaller();
        if (caller.role() != required) {
            throw new AccessDeniedException("Role " + required + " required");
        }
        return caller;
    }

    private static AuthenticatedUser requireAnyRole(Role first, Role second) {
        AuthenticatedUser caller = requireCaller();
        if (caller.role() != first && caller.role() != second) {
            throw new AccessDeniedException("Insufficient role for this operation");
        }
        return caller;
    }

    private static AuthenticatedUser requireCaller() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) {
            throw new UnauthorizedException("Authentication required");
        }
        return user;
    }

    /**
     * Request payload for creating a customer profile.
     */
    public record CreateCustomerRequest(
            @NotBlank @Size(max = 150) String fullName,
            @NotBlank @Size(max = 32) String phoneNumber,
            @Size(max = 500) String defaultDeliveryAddress) {
    }

    /**
     * Request payload for creating a restaurant profile.
     */
    public record CreateRestaurantRequest(
            @NotBlank @Size(max = 200) String name,
            @NotBlank @Size(max = 500) String address,
            @NotBlank @Size(max = 32) String phoneNumber,
            @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
            @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude,
            Boolean open) {
    }

    /**
     * Request payload for creating a rider profile.
     */
    public record CreateRiderRequest(
            @NotBlank @Size(max = 150) String fullName,
            @NotBlank @Size(max = 32) String phoneNumber,
            @Min(1) @Max(10) Integer maxCapacity) {
    }

    /**
     * Created customer profile response.
     */
    public record CustomerProfileResponse(
            String id,
            String userId,
            String fullName,
            String phoneNumber) {
    }

    /**
     * Created restaurant profile response.
     */
    public record RestaurantProfileResponse(
            String id,
            String ownerUserId,
            String name,
            double latitude,
            double longitude,
            boolean open) {
    }

    /**
     * Created rider profile response.
     */
    public record RiderProfileResponse(
            String id,
            String userId,
            String fullName,
            String phoneNumber,
            String status,
            int maxCapacity,
            int activeOrderCount) {
    }
}
