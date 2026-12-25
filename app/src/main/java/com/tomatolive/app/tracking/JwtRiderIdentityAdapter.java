package com.tomatolive.app.tracking;

import com.tomatolive.auth.domain.model.AuthenticatedUser;
import com.tomatolive.auth.domain.model.Role;
import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.UnauthorizedException;
import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.tracking.application.port.RiderIdentityPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

/**
 * Verifies that the path rider ID belongs to the authenticated JWT rider identity.
 */
@Component
public class JwtRiderIdentityAdapter implements RiderIdentityPort {

    private final JdbcTemplate jdbcTemplate;

    public JwtRiderIdentityAdapter(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void verifyCallerOwnsRider(EntityId riderId) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser caller)) {
            throw new UnauthorizedException("Authentication required");
        }
        if (caller.role() != Role.RIDER) {
            throw new AccessDeniedException("Only riders can submit location updates");
        }
        List<UUID> ownerIds = jdbcTemplate.query(
                "SELECT user_id FROM riders WHERE id = ?",
                (rs, rowNum) -> rs.getObject("user_id", UUID.class),
                riderId.value());
        if (ownerIds.isEmpty() || !caller.userId().value().equals(ownerIds.getFirst())) {
            throw new AccessDeniedException("Rider identity does not match authenticated token");
        }
    }
}
