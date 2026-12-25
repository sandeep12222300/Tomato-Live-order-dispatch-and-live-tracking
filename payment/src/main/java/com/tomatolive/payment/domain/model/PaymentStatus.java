package com.tomatolive.payment.domain.model;

import com.tomatolive.common.domain.exception.DomainRuleViolationException;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Controlled payment lifecycle states with explicit transition rules.
 */
public enum PaymentStatus {
    PENDING,
    AUTHORISED,
    CAPTURED,
    FAILED,
    REFUNDED;

    private static final Map<PaymentStatus, Set<PaymentStatus>> ALLOWED_TRANSITIONS = buildTransitions();

    private static Map<PaymentStatus, Set<PaymentStatus>> buildTransitions() {
        EnumMap<PaymentStatus, Set<PaymentStatus>> map = new EnumMap<>(PaymentStatus.class);
        map.put(PENDING, EnumSet.of(AUTHORISED, CAPTURED, FAILED));
        map.put(AUTHORISED, EnumSet.of(CAPTURED, FAILED, REFUNDED));
        map.put(CAPTURED, EnumSet.of(REFUNDED));
        map.put(FAILED, EnumSet.noneOf(PaymentStatus.class));
        map.put(REFUNDED, EnumSet.noneOf(PaymentStatus.class));
        return map;
    }

    public boolean canTransitionTo(PaymentStatus target) {
        return target != null && ALLOWED_TRANSITIONS.get(this).contains(target);
    }

    public void requireTransitionTo(PaymentStatus target) {
        Objects.requireNonNull(target, "target payment status must not be null");
        if (!canTransitionTo(target)) {
            throw new DomainRuleViolationException(
                    "Invalid payment status transition: " + this + " -> " + target);
        }
    }

    public boolean isTerminal() {
        return ALLOWED_TRANSITIONS.get(this).isEmpty();
    }
}
