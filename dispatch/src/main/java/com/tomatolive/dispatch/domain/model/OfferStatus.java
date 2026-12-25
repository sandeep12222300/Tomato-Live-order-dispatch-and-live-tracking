package com.tomatolive.dispatch.domain.model;

import com.tomatolive.common.domain.exception.DuplicateResourceException;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Controlled dispatch offer state machine.
 * Core states: PENDING, ACCEPTED, EXPIRED, REJECTED (plus CANCELLED when superseded).
 */
public enum OfferStatus {
    PENDING,
    ACCEPTED,
    REJECTED,
    EXPIRED,
    CANCELLED;

    private static final Map<OfferStatus, Set<OfferStatus>> ALLOWED_TRANSITIONS = buildTransitions();

    private static Map<OfferStatus, Set<OfferStatus>> buildTransitions() {
        EnumMap<OfferStatus, Set<OfferStatus>> map = new EnumMap<>(OfferStatus.class);
        map.put(PENDING, EnumSet.of(ACCEPTED, REJECTED, EXPIRED, CANCELLED));
        map.put(ACCEPTED, EnumSet.noneOf(OfferStatus.class));
        map.put(REJECTED, EnumSet.noneOf(OfferStatus.class));
        map.put(EXPIRED, EnumSet.noneOf(OfferStatus.class));
        map.put(CANCELLED, EnumSet.noneOf(OfferStatus.class));
        return map;
    }

    public boolean canTransitionTo(OfferStatus target) {
        return target != null && ALLOWED_TRANSITIONS.get(this).contains(target);
    }

    public void requireTransitionTo(OfferStatus target) {
        Objects.requireNonNull(target, "target offer status must not be null");
        if (!canTransitionTo(target)) {
            throw new DuplicateResourceException(
                    "Offer cannot transition from " + this + " to " + target);
        }
    }

    public boolean isTerminal() {
        return ALLOWED_TRANSITIONS.get(this).isEmpty();
    }
}
