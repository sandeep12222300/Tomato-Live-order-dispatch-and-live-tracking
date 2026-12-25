package com.tomatolive.app.tracking;

import com.tomatolive.app.tracking.OrderTrackingService.OrderTrackContext;
import com.tomatolive.auth.domain.model.AuthenticatedUser;
import com.tomatolive.auth.domain.model.Role;
import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.ResourceNotFoundException;
import com.tomatolive.common.domain.exception.UnauthorizedException;
import com.tomatolive.tracking.domain.model.TrackingEvent;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.UUID;

/**
 * Server-Sent Events endpoint streaming real-time order status, rider location, and ETA updates.
 * Strictly restricted to the owning customer (or ADMIN).
 */
@RestController
@Tag(name = "Tracking", description = "Real-time order and rider location tracking")
public class OrderTrackingController {

    private final OrderTrackingService trackingService;
    private final SseEmitterRegistry emitterRegistry;
    private final long sseTimeoutMs;

    public OrderTrackingController(
            OrderTrackingService trackingService,
            SseEmitterRegistry emitterRegistry,
            @Value("${tomatolive.tracking.sse-timeout-ms:1800000}") long sseTimeoutMs) {
        this.trackingService = trackingService;
        this.emitterRegistry = emitterRegistry;
        this.sseTimeoutMs = sseTimeoutMs;
    }

    @GetMapping(path = "/api/orders/{id}/track", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Subscribe to real-time SSE tracking events for an owned order")
    public SseEmitter trackOrder(
            @PathVariable UUID id,
            @RequestHeader(value = "Last-Event-ID", required = false) String lastEventId,
            HttpServletResponse response) {
        AuthenticatedUser caller = requireAuthenticatedCaller();
        OrderTrackContext ctx = trackingService.loadOrderTrackContext(id)
                .orElseThrow(() -> new ResourceNotFoundException("Order", id.toString()));

        if (caller.role() != Role.ADMIN && !caller.userId().value().equals(ctx.customerUserId())) {
            throw new AccessDeniedException("Customer is not authorized to track this order");
        }

        // Prevent buffering by nginx / API gateways
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader("Cache-Control", "no-cache");

        SseEmitter emitter = emitterRegistry.register(id.toString(), sseTimeoutMs);
        List<TrackingEvent> snapshot = trackingService.buildInitialSnapshot(ctx, lastEventId);
        for (TrackingEvent event : snapshot) {
            emitterRegistry.sendEvent(id.toString(), emitter, event);
        }
        return emitter;
    }

    private static AuthenticatedUser requireAuthenticatedCaller() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser user)) {
            throw new UnauthorizedException("Authentication required");
        }
        return user;
    }
}
