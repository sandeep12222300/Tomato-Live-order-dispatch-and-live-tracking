package com.tomatolive.order.domain.model;

import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.DomainRuleViolationException;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Explicit finite state machine enforcing both allowed order status transitions
 * and actor-specific transition permissions.
 *
 * <p>Core flow: PLACED -> ACCEPTED -> READY -> PICKED_UP -> DELIVERED.
 * ASSIGNED is an internal dispatch state and cannot be invoked by customers or restaurants.
 */
public final class OrderStateMachine {

    private static final Map<TransitionKey, Set<OrderActorRole>> TRANSITIONS = buildTransitions();

    private OrderStateMachine() {
    }

    private static Map<TransitionKey, Set<OrderActorRole>> buildTransitions() {
        Map<TransitionKey, Set<OrderActorRole>> map = new java.util.HashMap<>();

        map.put(new TransitionKey(OrderStatus.PLACED, OrderStatus.ACCEPTED),
                EnumSet.of(OrderActorRole.RESTAURANT, OrderActorRole.ADMIN));
        map.put(new TransitionKey(OrderStatus.PLACED, OrderStatus.CANCELLED),
                EnumSet.of(OrderActorRole.CUSTOMER, OrderActorRole.RESTAURANT, OrderActorRole.ADMIN));

        map.put(new TransitionKey(OrderStatus.ACCEPTED, OrderStatus.READY),
                EnumSet.of(OrderActorRole.RESTAURANT, OrderActorRole.ADMIN));
        map.put(new TransitionKey(OrderStatus.ACCEPTED, OrderStatus.CANCELLED),
                EnumSet.of(OrderActorRole.CUSTOMER, OrderActorRole.RESTAURANT, OrderActorRole.ADMIN));

        // Internal dispatch state — never exposed as a shortcut to customers or restaurants
        map.put(new TransitionKey(OrderStatus.READY, OrderStatus.ASSIGNED),
                EnumSet.of(OrderActorRole.ADMIN));
        map.put(new TransitionKey(OrderStatus.READY, OrderStatus.PICKED_UP),
                EnumSet.of(OrderActorRole.RIDER, OrderActorRole.ADMIN));
        map.put(new TransitionKey(OrderStatus.READY, OrderStatus.CANCELLED),
                EnumSet.of(OrderActorRole.ADMIN));

        map.put(new TransitionKey(OrderStatus.ASSIGNED, OrderStatus.PICKED_UP),
                EnumSet.of(OrderActorRole.RIDER, OrderActorRole.ADMIN));
        map.put(new TransitionKey(OrderStatus.ASSIGNED, OrderStatus.CANCELLED),
                EnumSet.of(OrderActorRole.ADMIN));

        map.put(new TransitionKey(OrderStatus.PICKED_UP, OrderStatus.DELIVERED),
                EnumSet.of(OrderActorRole.RIDER, OrderActorRole.ADMIN));

        return Map.copyOf(map);
    }

    public static void validateTransition(OrderStatus current, OrderStatus target, OrderActorRole actorRole) {
        Objects.requireNonNull(current, "current status must not be null");
        Objects.requireNonNull(target, "target status must not be null");
        Objects.requireNonNull(actorRole, "actorRole must not be null");

        if (current.isTerminal()) {
            throw new DomainRuleViolationException(
                    "Order is in terminal status " + current + " and cannot transition to " + target);
        }

        if (target.isInternalOnly() && actorRole != OrderActorRole.ADMIN) {
            throw new AccessDeniedException(
                    "Status " + target + " is an internal dispatch state and cannot be set by " + actorRole);
        }

        Set<OrderActorRole> allowedActors = TRANSITIONS.get(new TransitionKey(current, target));
        if (allowedActors == null) {
            throw new DomainRuleViolationException(
                    "Invalid order status transition: " + current + " -> " + target);
        }

        if (!allowedActors.contains(actorRole)) {
            throw new AccessDeniedException(
                    "Role " + actorRole + " is not permitted to transition order from " + current + " to " + target);
        }
    }

    public static Set<OrderStatus> allowedTargetsFrom(OrderStatus current) {
        Map<OrderStatus, Set<OrderStatus>> targetsBySource = new EnumMap<>(OrderStatus.class);
        for (OrderStatus status : OrderStatus.values()) {
            targetsBySource.put(status, EnumSet.noneOf(OrderStatus.class));
        }
        for (TransitionKey key : TRANSITIONS.keySet()) {
            targetsBySource.get(key.from()).add(key.to());
        }
        return Set.copyOf(targetsBySource.get(current));
    }

    private record TransitionKey(OrderStatus from, OrderStatus to) {
    }
}
