package com.tomatolive.dispatch;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.dispatch.domain.model.AssignmentStatus;
import com.tomatolive.dispatch.domain.model.DispatchOffer;
import com.tomatolive.dispatch.domain.model.OfferStatus;
import com.tomatolive.dispatch.domain.model.RiderAssignment;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DispatchDomainTest {

    private static final Instant NOW = Instant.parse("2026-12-24T07:00:00Z");

    @Test
    void offerRequiresExpiryAfterOfferedAt() {
        assertThatThrownBy(() -> new DispatchOffer(
                EntityId.generate(), EntityId.generate(), EntityId.generate(),
                OfferStatus.PENDING, NOW, NOW, null, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void offerRejectsResponseBeforeOfferedAt() {
        assertThatThrownBy(() -> new DispatchOffer(
                EntityId.generate(), EntityId.generate(), EntityId.generate(),
                OfferStatus.ACCEPTED, NOW, NOW.plusSeconds(60), NOW.minusSeconds(1), NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void assignmentStatusDistinguishesActiveFromTerminal() {
        assertThat(AssignmentStatus.ACTIVE.isActive()).isTrue();
        assertThat(AssignmentStatus.PICKED_UP.isActive()).isTrue();
        assertThat(AssignmentStatus.COMPLETED.isActive()).isFalse();
        assertThat(AssignmentStatus.CANCELLED.isActive()).isFalse();
        assertThat(AssignmentStatus.FAILED.isActive()).isFalse();
    }

    @Test
    void assignmentRejectsPickupBeforeAssignedAt() {
        assertThatThrownBy(() -> new RiderAssignment(
                EntityId.generate(), EntityId.generate(), EntityId.generate(), null,
                AssignmentStatus.PICKED_UP, NOW, NOW.minusSeconds(5), null, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void offerStateMachineEnforcesPendingToTerminalOnly() {
        assertThat(OfferStatus.PENDING.canTransitionTo(OfferStatus.ACCEPTED)).isTrue();
        assertThat(OfferStatus.PENDING.canTransitionTo(OfferStatus.EXPIRED)).isTrue();
        assertThat(OfferStatus.PENDING.canTransitionTo(OfferStatus.REJECTED)).isTrue();
        assertThat(OfferStatus.EXPIRED.canTransitionTo(OfferStatus.ACCEPTED)).isFalse();
        assertThat(OfferStatus.ACCEPTED.isTerminal()).isTrue();
    }
}
