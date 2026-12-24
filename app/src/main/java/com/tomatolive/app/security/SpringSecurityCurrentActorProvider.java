package com.tomatolive.app.security;

import com.tomatolive.auth.domain.model.AuthenticatedUser;
import com.tomatolive.common.domain.exception.UnauthorizedException;
import com.tomatolive.order.application.service.CurrentActor;
import com.tomatolive.order.domain.model.OrderActorRole;
import com.tomatolive.order.presentation.CurrentActorProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Bridges verified JWT identity from Spring Security into the order module.
 */
@Component
public class SpringSecurityCurrentActorProvider implements CurrentActorProvider {

    @Override
    public CurrentActor requireCurrentActor() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AuthenticatedUser user)) {
            throw new UnauthorizedException("Authentication required");
        }
        return new CurrentActor(user.userId(), OrderActorRole.valueOf(user.role().name()));
    }
}
