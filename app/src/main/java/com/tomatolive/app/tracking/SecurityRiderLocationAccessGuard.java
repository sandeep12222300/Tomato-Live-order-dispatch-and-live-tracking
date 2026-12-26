package com.tomatolive.app.tracking;

import com.tomatolive.auth.domain.model.AuthenticatedUser;
import com.tomatolive.auth.domain.model.Role;
import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.UnauthorizedException;
import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.tracking.presentation.RiderLocationAccessGuard;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Enforces that rider coordinates can only be read by ADMIN, the rider themselves,
 * or a customer whose active order is currently assigned to that rider.
 */
@Component
public class SecurityRiderLocationAccessGuard implements RiderLocationAccessGuard {

    private final JdbcTemplate jdbcTemplate;

    public SecurityRiderLocationAccessGuard(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void verifyCanReadRiderLocation(EntityId riderId) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser caller)) {
            throw new UnauthorizedException("Authentication required");
        }
        if (caller.role() == Role.ADMIN) {
            return;
        }
        if (caller.role() == Role.RIDER) {
            List<UUID> owners = jdbcTemplate.query(
                    "SELECT user_id FROM riders WHERE id = ?",
                    (rs, rowNum) -> rs.getObject("user_id", UUID.class),
                    riderId.value());
            if (!owners.isEmpty() && caller.userId().value().equals(owners.getFirst())) {
                return;
            }
            throw new AccessDeniedException("Riders may only access their own location");
        }
        if (caller.role() == Role.CUSTOMER) {
            Integer activeCount = jdbcTemplate.queryForObject("""
                    SELECT COUNT(*)
                    FROM rider_assignments a
                    JOIN orders o ON o.id = a.order_id
                    JOIN customers c ON c.id = o.customer_id
                    WHERE a.rider_id = ?
                      AND a.status IN ('ACTIVE', 'PICKED_UP')
                      AND c.user_id = ?
                    """, Integer.class, riderId.value(), caller.userId().value());
            if (activeCount != null && activeCount > 0) {
                return;
            }
            throw new AccessDeniedException("Customer is not assigned to this rider");
        }
        throw new AccessDeniedException("Insufficient role to read rider location");
    }
}
