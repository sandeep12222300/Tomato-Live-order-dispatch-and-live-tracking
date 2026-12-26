package com.tomatolive.order.presentation;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.order.application.service.CurrentActor;
import com.tomatolive.order.application.service.OrderCommands.CommandOutcome;
import com.tomatolive.order.application.service.OrderCommands.CreateOrderCommand;
import com.tomatolive.order.application.service.OrderCommands.OrderItemInput;
import com.tomatolive.order.application.service.OrderCommands.TransitionOrderCommand;
import com.tomatolive.order.application.service.OrderManagementService;
import com.tomatolive.order.application.service.OrderResponse;
import com.tomatolive.order.domain.model.OrderStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * REST endpoints for order creation, retrieval, and state transitions.
 * Contains no business rules — delegates everything to {@link OrderManagementService}.
 */
@RestController
@RequestMapping("/api/orders")
@Tag(name = "Orders", description = "Order lifecycle management")
public class OrderController {

    private static final String HEADER_IDEMPOTENCY_KEY = "Idempotency-Key";
    private static final String HEADER_IDEMPOTENCY_REPLAYED = "Idempotency-Replayed";

    private final OrderManagementService orderService;
    private final CurrentActorProvider currentActorProvider;

    public OrderController(OrderManagementService orderService,
                           CurrentActorProvider currentActorProvider) {
        this.orderService = orderService;
        this.currentActorProvider = currentActorProvider;
    }

    @PostMapping
    @Operation(summary = "Create a new order (totals are calculated server-side)")
    public ResponseEntity<OrderResponse> createOrder(
            @Valid @RequestBody CreateOrderRequest request,
            @RequestHeader(value = HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        CurrentActor actor = currentActorProvider.requireCurrentActor();
        CreateOrderCommand command = new CreateOrderCommand(
                EntityId.of(request.restaurantId()),
                request.deliveryAddress(),
                request.currency(),
                request.items().stream()
                        .map(i -> new OrderItemInput(i.menuItemId(), i.name(), i.quantity(), i.unitPrice()))
                        .toList(),
                request.deliveryLatitude(),
                request.deliveryLongitude());
        CommandOutcome outcome = orderService.createOrder(command, idempotencyKey, actor);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HEADER_IDEMPOTENCY_REPLAYED, Boolean.toString(outcome.replayed()))
                .body(outcome.response());
    }

    @PostMapping("/{id}/status")
    @Operation(summary = "Transition an order to a new status")
    public ResponseEntity<OrderResponse> transitionStatus(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateOrderStatusRequest request,
            @RequestHeader(value = HEADER_IDEMPOTENCY_KEY, required = false) String idempotencyKey) {
        CurrentActor actor = currentActorProvider.requireCurrentActor();
        TransitionOrderCommand command = new TransitionOrderCommand(request.status(), request.reason());
        CommandOutcome outcome = orderService.transitionStatus(EntityId.of(id), command, idempotencyKey, actor);
        return ResponseEntity.ok()
                .header(HEADER_IDEMPOTENCY_REPLAYED, Boolean.toString(outcome.replayed()))
                .body(outcome.response());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Retrieve an order by ID")
    public ResponseEntity<OrderResponse> getOrder(@PathVariable UUID id) {
        CurrentActor actor = currentActorProvider.requireCurrentActor();
        return ResponseEntity.ok(orderService.getOrder(EntityId.of(id), actor));
    }

    public record CreateOrderRequest(
            @NotNull UUID restaurantId,
            @NotBlank @Size(max = 500) String deliveryAddress,
            @Size(min = 3, max = 3) String currency,
            @NotEmpty List<@Valid OrderItemRequest> items,
            @DecimalMin("-90.0") @DecimalMax("90.0") Double deliveryLatitude,
            @DecimalMin("-180.0") @DecimalMax("180.0") Double deliveryLongitude) {
    }

    public record OrderItemRequest(
            @NotBlank @Size(max = 100) String menuItemId,
            @NotBlank @Size(max = 200) String name,
            @Min(1) int quantity,
            @NotNull @DecimalMin(value = "0.00") BigDecimal unitPrice) {
    }

    public record UpdateOrderStatusRequest(
            @NotNull OrderStatus status,
            @Size(max = 500) String reason) {
    }
}
