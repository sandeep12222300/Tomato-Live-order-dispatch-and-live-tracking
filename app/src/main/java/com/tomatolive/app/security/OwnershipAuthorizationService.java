package com.tomatolive.app.security;

import com.tomatolive.auth.domain.model.AuthenticatedUser;
import com.tomatolive.auth.domain.model.Role;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Ownership authorization checks callable from {@code @PreAuthorize} expressions.
 * All caller identities are read strictly from the verified JWT {@link AuthenticatedUser},
 * never from request bodies or query parameters.
 */
@Component("ownershipGuard")
public class OwnershipAuthorizationService {

    private final JdbcTemplate jdbcTemplate;

    public OwnershipAuthorizationService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public boolean canAccessOrder(Authentication authentication, UUID orderId) {
        AuthenticatedUser caller = extractCaller(authentication);
        if (caller == null || orderId == null) {
            return false;
        }
        if (caller.role() == Role.ADMIN) {
            return true;
        }
        if (caller.role() == Role.CUSTOMER) {
            return exists("""
                    SELECT 1 FROM orders o
                    JOIN customers c ON c.id = o.customer_id
                    WHERE o.id = ? AND c.user_id = ?
                    """, orderId, caller.userId().value());
        }
        if (caller.role() == Role.RESTAURANT) {
            return exists("""
                    SELECT 1 FROM orders o
                    JOIN restaurants r ON r.id = o.restaurant_id
                    WHERE o.id = ? AND r.owner_user_id = ?
                    """, orderId, caller.userId().value());
        }
        return false;
    }

    public boolean canAccessOffer(Authentication authentication, UUID offerId) {
        AuthenticatedUser caller = extractCaller(authentication);
        if (caller == null || offerId == null) {
            return false;
        }
        if (caller.role() == Role.ADMIN) {
            return true;
        }
        if (caller.role() == Role.RIDER) {
            return exists("""
                    SELECT 1 FROM dispatch_offers d
                    JOIN riders r ON r.id = d.rider_id
                    WHERE d.id = ? AND r.user_id = ?
                    """, offerId, caller.userId().value());
        }
        return false;
    }

    public boolean canAccessAssignment(Authentication authentication, UUID assignmentId) {
        AuthenticatedUser caller = extractCaller(authentication);
        if (caller == null || assignmentId == null) {
            return false;
        }
        if (caller.role() == Role.ADMIN) {
            return true;
        }
        if (caller.role() == Role.RIDER) {
            return exists("""
                    SELECT 1 FROM rider_assignments a
                    JOIN riders r ON r.id = a.rider_id
                    WHERE a.id = ? AND r.user_id = ?
                    """, assignmentId, caller.userId().value());
        }
        return false;
    }

    public boolean canAccessCustomer(Authentication authentication, UUID customerId) {
        AuthenticatedUser caller = extractCaller(authentication);
        if (caller == null || customerId == null) {
            return false;
        }
        if (caller.role() == Role.ADMIN) {
            return true;
        }
        return caller.role() == Role.CUSTOMER && exists("""
                SELECT 1 FROM customers c
                WHERE c.id = ? AND c.user_id = ?
                """, customerId, caller.userId().value());
    }

    public boolean canAccessRestaurant(Authentication authentication, UUID restaurantId) {
        AuthenticatedUser caller = extractCaller(authentication);
        if (caller == null || restaurantId == null) {
            return false;
        }
        if (caller.role() == Role.ADMIN) {
            return true;
        }
        return caller.role() == Role.RESTAURANT && exists("""
                SELECT 1 FROM restaurants r
                WHERE r.id = ? AND r.owner_user_id = ?
                """, restaurantId, caller.userId().value());
    }

    public boolean isSelfOrAdmin(Authentication authentication, UUID targetUserId) {
        AuthenticatedUser caller = extractCaller(authentication);
        if (caller == null || targetUserId == null) {
            return false;
        }
        return caller.role() == Role.ADMIN || caller.userId().value().equals(targetUserId);
    }

    public UUID requireRiderUserId(Authentication authentication) {
        AuthenticatedUser caller = extractCaller(authentication);
        if (caller == null || caller.role() != Role.RIDER) {
            throw new AccessDeniedException("Rider role required");
        }
        return caller.userId().value();
    }

    private boolean exists(String sql, UUID resourceId, UUID userId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(1) FROM (" + sql + ") owned",
                Integer.class,
                resourceId,
                userId);
        return count != null && count > 0;
    }

    private static AuthenticatedUser extractCaller(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        Object principal = authentication.getPrincipal();
        return principal instanceof AuthenticatedUser user ? user : null;
    }
}
