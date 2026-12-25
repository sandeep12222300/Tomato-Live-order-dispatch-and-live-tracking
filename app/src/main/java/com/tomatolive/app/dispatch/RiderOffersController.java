package com.tomatolive.app.dispatch;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.tomatolive.app.dispatch.OfferAcceptanceService.AcceptanceResult;
import com.tomatolive.auth.domain.model.AuthenticatedUser;
import com.tomatolive.auth.domain.model.Role;
import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.UnauthorizedException;
import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.dispatch.application.port.DispatchOfferRepository;
import com.tomatolive.dispatch.domain.model.DispatchOffer;
import com.tomatolive.dispatch.domain.model.OfferStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Rider-facing dispatch offer endpoints.
 * Verifies rider identity strictly against the authenticated JWT before listing or accepting offers.
 */
@RestController
@Tag(name = "Dispatch", description = "Rider assignment and dispatch offers")
public class RiderOffersController {

    private final JdbcTemplate jdbcTemplate;
    private final DispatchOfferRepository offerRepository;
    private final OfferAcceptanceService acceptanceService;

    public RiderOffersController(JdbcTemplate jdbcTemplate,
                                 DispatchOfferRepository offerRepository,
                                 OfferAcceptanceService acceptanceService) {
        this.jdbcTemplate = jdbcTemplate;
        this.offerRepository = offerRepository;
        this.acceptanceService = acceptanceService;
    }

    @GetMapping("/api/riders/{id}/offers")
    @Operation(summary = "List dispatch offers for the authenticated rider")
    public ResponseEntity<OffersEnvelope> listOffers(@PathVariable UUID id) {
        verifyCallerOwnsRider(id);
        List<OfferResponse> offers = offerRepository.findByRiderId(EntityId.of(id)).stream()
                .map(OfferResponse::from)
                .toList();
        return ResponseEntity.ok(new OffersEnvelope(offers));
    }

    @PostMapping("/api/riders/{id}/offers/{offerId}/accept")
    @Operation(summary = "Accept a pending dispatch offer atomically")
    public ResponseEntity<AcceptanceResult> acceptOffer(@PathVariable UUID id,
                                                        @PathVariable UUID offerId) {
        AuthenticatedUser caller = verifyCallerOwnsRider(id);
        AcceptanceResult result = acceptanceService.acceptOffer(id, offerId, caller.userId().value());
        return ResponseEntity.ok(result);
    }

    private AuthenticatedUser verifyCallerOwnsRider(UUID riderId) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !(auth.getPrincipal() instanceof AuthenticatedUser caller)) {
            throw new UnauthorizedException("Authentication required");
        }
        if (caller.role() != Role.RIDER) {
            throw new AccessDeniedException("Rider role required");
        }
        List<UUID> owners = jdbcTemplate.query(
                "SELECT user_id FROM riders WHERE id = ?",
                (rs, rowNum) -> rs.getObject("user_id", UUID.class),
                riderId);
        if (owners.isEmpty() || !caller.userId().value().equals(owners.getFirst())) {
            throw new AccessDeniedException("Rider identity does not match authenticated token");
        }
        return caller;
    }

    /**
     * Envelope matching the external evaluation contract:
     * {@code {"offers": [{"offer_id": "...", "order_id": "..."}]}}.
     */
    public record OffersEnvelope(List<OfferResponse> offers) {
    }

    /**
     * Individual offer item containing snake_case evaluation keys and offer lifecycle metadata.
     */
    public record OfferResponse(
            @JsonProperty("offer_id") String offerId,
            @JsonProperty("order_id") String orderId,
            @JsonProperty("rider_id") String riderId,
            OfferStatus status,
            @JsonProperty("offered_at") Instant offeredAt,
            @JsonProperty("expires_at") Instant expiresAt,
            @JsonProperty("responded_at") Instant respondedAt) {

        static OfferResponse from(DispatchOffer offer) {
            return new OfferResponse(
                    offer.getId().toString(),
                    offer.getOrderId().toString(),
                    offer.getRiderId().toString(),
                    offer.getStatus(),
                    offer.getOfferedAt(),
                    offer.getExpiresAt(),
                    offer.getRespondedAt());
        }
    }
}
