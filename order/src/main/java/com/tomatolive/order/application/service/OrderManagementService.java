package com.tomatolive.order.application.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.DomainRuleViolationException;
import com.tomatolive.common.domain.exception.DuplicateResourceException;
import com.tomatolive.common.domain.exception.ResourceNotFoundException;
import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.order.application.port.OrderAssignmentSyncPort;
import com.tomatolive.order.application.port.OrderDirectoryPort;
import com.tomatolive.order.application.port.OrderDirectoryPort.RestaurantSnapshot;
import com.tomatolive.order.application.port.OrderEventRepository;
import com.tomatolive.order.application.port.OrderIdempotencyPort;
import com.tomatolive.order.application.port.OrderIdempotencyPort.StoredIdempotencyResponse;
import com.tomatolive.order.application.port.OrderOutboxPort;
import com.tomatolive.order.application.port.OrderRepository;
import com.tomatolive.order.application.port.OrderStatusEventPublisher;
import com.tomatolive.order.application.service.OrderCommands.CommandOutcome;
import com.tomatolive.order.application.service.OrderCommands.CreateOrderCommand;
import com.tomatolive.order.application.service.OrderCommands.TransitionOrderCommand;
import com.tomatolive.order.domain.model.Order;
import com.tomatolive.order.domain.model.OrderActorRole;
import com.tomatolive.order.domain.model.OrderEvent;
import com.tomatolive.order.domain.model.OrderItem;
import com.tomatolive.order.domain.model.OrderPaymentStatus;
import com.tomatolive.order.domain.model.OrderPricing;
import com.tomatolive.order.domain.model.OrderPricing.PricingBreakdown;
import com.tomatolive.order.domain.model.OrderStateMachine;
import com.tomatolive.order.domain.model.OrderStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * Transactional application service coordinating order creation, state transitions,
 * server-side pricing, idempotency checks, audit events, and outbox publication.
 */
@Service
public class OrderManagementService {

    private static final String DEFAULT_CURRENCY = "INR";
    private static final Duration IDEMPOTENCY_TTL = Duration.ofHours(24);
    private static final int HTTP_OK = 200;
    private static final int HTTP_CREATED = 201;

    private final OrderRepository orderRepository;
    private final OrderEventRepository orderEventRepository;
    private final OrderDirectoryPort directoryPort;
    private final OrderOutboxPort outboxPort;
    private final OrderIdempotencyPort idempotencyPort;
    private final Optional<OrderStatusEventPublisher> statusEventPublisher;
    private final Optional<OrderAssignmentSyncPort> assignmentSyncPort;
    private final ObjectMapper objectMapper;
    private final boolean requirePaymentBeforeAccept;

    public OrderManagementService(OrderRepository orderRepository,
                                  OrderEventRepository orderEventRepository,
                                  OrderDirectoryPort directoryPort,
                                  OrderOutboxPort outboxPort,
                                  OrderIdempotencyPort idempotencyPort,
                                  Optional<OrderStatusEventPublisher> statusEventPublisher,
                                  Optional<OrderAssignmentSyncPort> assignmentSyncPort,
                                  ObjectMapper objectMapper,
                                  @Value("${tomatolive.order.require-payment-before-accept:true}")
                                  boolean requirePaymentBeforeAccept) {
        this.orderRepository = orderRepository;
        this.orderEventRepository = orderEventRepository;
        this.directoryPort = directoryPort;
        this.outboxPort = outboxPort;
        this.idempotencyPort = idempotencyPort;
        this.statusEventPublisher = statusEventPublisher;
        this.assignmentSyncPort = assignmentSyncPort;
        this.objectMapper = objectMapper;
        this.requirePaymentBeforeAccept = requirePaymentBeforeAccept;
    }

    @Transactional
    public CommandOutcome createOrder(CreateOrderCommand command,
                                      String idempotencyKey,
                                      CurrentActor actor) {
        if (actor.role() != OrderActorRole.CUSTOMER) {
            throw new AccessDeniedException("Only customers can place orders");
        }
        String scope = "orders.create:" + actor.userId();
        String normalizedKey = normalizeKey(idempotencyKey);
        String requestHash = hashCreateCommand(command);

        if (normalizedKey != null) {
            Optional<OrderResponse> replayed = checkIdempotency(scope, normalizedKey, requestHash);
            if (replayed.isPresent()) {
                return new CommandOutcome(replayed.get(), true);
            }
        }

        EntityId customerId = directoryPort.findCustomerIdByUserId(actor.userId())
                .orElseThrow(() -> new ResourceNotFoundException("Customer profile", actor.userId().toString()));

        RestaurantSnapshot restaurant = directoryPort.findRestaurantById(command.restaurantId())
                .orElseThrow(() -> new ResourceNotFoundException("Restaurant", command.restaurantId().toString()));
        if (!restaurant.open()) {
            throw new DomainRuleViolationException("Restaurant is currently closed");
        }

        List<OrderItem> items = command.items().stream()
                .map(i -> new OrderItem(i.menuItemId(), i.name(), i.quantity(), i.unitPrice()))
                .toList();
        PricingBreakdown pricing = OrderPricing.calculate(items);
        String currency = (command.currency() == null || command.currency().isBlank())
                ? DEFAULT_CURRENCY
                : command.currency().trim().toUpperCase();

        Instant now = Instant.now();
        Order order = new Order(
                EntityId.generate(),
                customerId,
                restaurant.id(),
                OrderStatus.PLACED,
                OrderPaymentStatus.AWAITING_PAYMENT,
                command.deliveryAddress(),
                command.deliveryLatitude(),
                command.deliveryLongitude(),
                currency,
                items,
                pricing.subtotal(),
                pricing.deliveryFee(),
                pricing.tax(),
                pricing.total(),
                now,
                now,
                now);

        Order saved = orderRepository.save(order);
        String eventPayload = toJson(new CreatedEventPayload(
                saved.getTotalAmount().toPlainString(), saved.getCurrency(), saved.getItems().size()));
        orderEventRepository.save(new OrderEvent(
                EntityId.generate(),
                saved.getId(),
                null,
                OrderStatus.PLACED,
                actor.userId(),
                "Order placed",
                eventPayload,
                now));

        OrderResponse response = OrderResponse.from(saved);
        if (normalizedKey != null) {
            idempotencyPort.store(scope, normalizedKey, requestHash, HTTP_CREATED,
                    toJson(response), now, now.plus(IDEMPOTENCY_TTL));
        }
        return new CommandOutcome(response, false);
    }

    @Transactional
    public CommandOutcome transitionStatus(EntityId orderId,
                                           TransitionOrderCommand command,
                                           String idempotencyKey,
                                           CurrentActor actor) {
        String scope = "orders.status:" + orderId + ":" + actor.userId();
        String normalizedKey = normalizeKey(idempotencyKey);
        String requestHash = hashTransitionCommand(orderId, command);

        if (normalizedKey != null) {
            Optional<OrderResponse> replayed = checkIdempotency(scope, normalizedKey, requestHash);
            if (replayed.isPresent()) {
                return new CommandOutcome(replayed.get(), true);
            }
        }

        Order order = orderRepository.findByIdForUpdate(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId.toString()));

        verifyOwnershipForAction(order, actor);
        OrderStateMachine.validateTransition(order.getStatus(), command.targetStatus(), actor.role());
        if (requirePaymentBeforeAccept
                && order.getStatus() == OrderStatus.PLACED
                && command.targetStatus() == OrderStatus.ACCEPTED
                && order.getPaymentStatus() != OrderPaymentStatus.PAID) {
            throw new DomainRuleViolationException(
                    "Order cannot be accepted before payment succeeds (current payment status: "
                            + order.getPaymentStatus() + ")");
        }

        Instant now = Instant.now();
        OrderStatus previousStatus = order.getStatus();
        Order updated = orderRepository.updateStatus(orderId, command.targetStatus(), now);

        orderEventRepository.save(new OrderEvent(
                EntityId.generate(),
                updated.getId(),
                previousStatus,
                updated.getStatus(),
                actor.userId(),
                command.reason(),
                null,
                now));

        if (updated.getStatus() == OrderStatus.READY) {
            outboxPort.publishOrderReady(updated, now);
        }
        assignmentSyncPort.ifPresent(sync -> sync.onOrderStatusChanged(updated.getId(), updated.getStatus(), now));

        OrderResponse response = OrderResponse.from(updated);
        if (normalizedKey != null) {
            idempotencyPort.store(scope, normalizedKey, requestHash, HTTP_OK,
                    toJson(response), now, now.plus(IDEMPOTENCY_TTL));
        }
        publishStatusAfterCommit(updated.getId(), updated.getStatus(), now);
        return new CommandOutcome(response, false);
    }

    private void publishStatusAfterCommit(EntityId orderId, OrderStatus status, Instant now) {
        statusEventPublisher.ifPresent(publisher -> {
            if (TransactionSynchronizationManager.isSynchronizationActive()) {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        publisher.publishOrderStatusChanged(orderId, status, now);
                    }
                });
            } else {
                publisher.publishOrderStatusChanged(orderId, status, now);
            }
        });
    }

    @Transactional(readOnly = true)
    public OrderResponse getOrder(EntityId orderId, CurrentActor actor) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResourceNotFoundException("Order", orderId.toString()));
        verifyOwnershipForAction(order, actor);
        return OrderResponse.from(order);
    }

    private void verifyOwnershipForAction(Order order, CurrentActor actor) {
        switch (actor.role()) {
            case ADMIN -> {
            }
            case CUSTOMER -> {
                EntityId ownerUserId = directoryPort.findCustomerOwnerUserId(order.getCustomerId())
                        .orElse(null);
                if (!actor.userId().equals(ownerUserId)) {
                    throw new AccessDeniedException("Customer does not own this order");
                }
            }
            case RESTAURANT -> {
                EntityId ownerUserId = directoryPort.findRestaurantById(order.getRestaurantId())
                        .map(RestaurantSnapshot::ownerUserId)
                        .orElse(null);
                if (!actor.userId().equals(ownerUserId)) {
                    throw new AccessDeniedException("Restaurant does not own this order");
                }
            }
            case RIDER -> {
                Optional<EntityId> assignedRiderUser = directoryPort.findActiveAssignedRiderUserId(order.getId());
                if (assignedRiderUser.isEmpty() || !actor.userId().equals(assignedRiderUser.get())) {
                    throw new AccessDeniedException("Rider is not assigned to this order");
                }
            }
        }
    }

    private Optional<OrderResponse> checkIdempotency(String scope, String key, String requestHash) {
        Optional<StoredIdempotencyResponse> existing = idempotencyPort.find(scope, key);
        if (existing.isEmpty()) {
            return Optional.empty();
        }
        StoredIdempotencyResponse stored = existing.get();
        if (!stored.requestHash().equals(requestHash)) {
            throw new DuplicateResourceException(
                    "Idempotency-Key was already used with a different request payload");
        }
        return Optional.of(fromJson(stored.responseBody()));
    }

    private static String normalizeKey(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String trimmed = key.trim();
        if (trimmed.length() > 128) {
            throw new IllegalArgumentException("Idempotency-Key must not exceed 128 characters");
        }
        return trimmed;
    }

    private static String hashCreateCommand(CreateOrderCommand command) {
        StringBuilder sb = new StringBuilder();
        sb.append(command.restaurantId()).append('|')
                .append(command.deliveryAddress() == null ? "" : command.deliveryAddress().trim()).append('|')
                .append(command.currency() == null ? DEFAULT_CURRENCY : command.currency().trim().toUpperCase());
        if (command.items() != null) {
            for (var item : command.items()) {
                sb.append('|')
                        .append(item.menuItemId() == null ? "" : item.menuItemId().trim()).append(':')
                        .append(item.name() == null ? "" : item.name().trim()).append(':')
                        .append(item.quantity()).append(':')
                        .append(item.unitPrice() == null ? "" : item.unitPrice().stripTrailingZeros().toPlainString());
            }
        }
        return sha256(sb.toString());
    }

    private static String hashTransitionCommand(EntityId orderId, TransitionOrderCommand command) {
        String canonical = orderId + "|"
                + command.targetStatus() + "|"
                + (command.reason() == null ? "" : command.reason().trim());
        return sha256(canonical);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm not available", ex);
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize JSON payload", ex);
        }
    }

    private OrderResponse fromJson(String json) {
        try {
            return objectMapper.readValue(json, OrderResponse.class);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to deserialize stored idempotency response", ex);
        }
    }

    private record CreatedEventPayload(String total, String currency, int itemCount) {
    }
}
