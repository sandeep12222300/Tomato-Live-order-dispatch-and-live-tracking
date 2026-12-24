package com.tomatolive.order;

import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.common.domain.exception.DomainRuleViolationException;
import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.order.domain.model.Order;
import com.tomatolive.order.domain.model.OrderActorRole;
import com.tomatolive.order.domain.model.OrderItem;
import com.tomatolive.order.domain.model.OrderPricing;
import com.tomatolive.order.domain.model.OrderStateMachine;
import com.tomatolive.order.domain.model.OrderStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderDomainTest {

    private static final Instant NOW = Instant.parse("2026-12-24T07:00:00Z");

    @Test
    void stateMachineAllowsPrimaryFlowWithCorrectActors() {
        assertThatCode(() -> OrderStateMachine.validateTransition(
                OrderStatus.PLACED, OrderStatus.ACCEPTED, OrderActorRole.RESTAURANT))
                .doesNotThrowAnyException();
        assertThatCode(() -> OrderStateMachine.validateTransition(
                OrderStatus.ACCEPTED, OrderStatus.READY, OrderActorRole.RESTAURANT))
                .doesNotThrowAnyException();
        assertThatCode(() -> OrderStateMachine.validateTransition(
                OrderStatus.READY, OrderStatus.ASSIGNED, OrderActorRole.ADMIN))
                .doesNotThrowAnyException();
        assertThatCode(() -> OrderStateMachine.validateTransition(
                OrderStatus.ASSIGNED, OrderStatus.PICKED_UP, OrderActorRole.RIDER))
                .doesNotThrowAnyException();
        assertThatCode(() -> OrderStateMachine.validateTransition(
                OrderStatus.READY, OrderStatus.PICKED_UP, OrderActorRole.RIDER))
                .doesNotThrowAnyException();
        assertThatCode(() -> OrderStateMachine.validateTransition(
                OrderStatus.PICKED_UP, OrderStatus.DELIVERED, OrderActorRole.RIDER))
                .doesNotThrowAnyException();
    }

    @Test
    void customerCannotMarkReadyOrUseInternalAssignedState() {
        assertThatThrownBy(() -> OrderStateMachine.validateTransition(
                OrderStatus.ACCEPTED, OrderStatus.READY, OrderActorRole.CUSTOMER))
                .isInstanceOf(AccessDeniedException.class);

        assertThatThrownBy(() -> OrderStateMachine.validateTransition(
                OrderStatus.READY, OrderStatus.ASSIGNED, OrderActorRole.CUSTOMER))
                .isInstanceOf(AccessDeniedException.class);

        assertThatThrownBy(() -> OrderStateMachine.validateTransition(
                OrderStatus.READY, OrderStatus.ASSIGNED, OrderActorRole.RESTAURANT))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void stateMachineBlocksInvalidAndTerminalTransitions() {
        assertThatThrownBy(() -> OrderStateMachine.validateTransition(
                OrderStatus.PLACED, OrderStatus.DELIVERED, OrderActorRole.ADMIN))
                .isInstanceOf(DomainRuleViolationException.class);

        assertThatThrownBy(() -> OrderStateMachine.validateTransition(
                OrderStatus.DELIVERED, OrderStatus.CANCELLED, OrderActorRole.ADMIN))
                .isInstanceOf(DomainRuleViolationException.class);

        assertThat(OrderStatus.DELIVERED.isTerminal()).isTrue();
        assertThat(OrderStatus.CANCELLED.isTerminal()).isTrue();
    }

    @Test
    void pricingCalculatorComputesServerSideTotals() {
        List<OrderItem> items = List.of(
                new OrderItem("m-1", "Margherita", 2, new BigDecimal("250.00")),
                new OrderItem("m-2", "Garlic Bread", 1, new BigDecimal("100.00")));
        OrderPricing.PricingBreakdown pricing = OrderPricing.calculate(items);

        assertThat(pricing.subtotal()).isEqualByComparingTo("600.00");
        assertThat(pricing.deliveryFee()).isEqualByComparingTo("30.00");
        assertThat(pricing.tax()).isEqualByComparingTo("30.00");
        assertThat(pricing.total()).isEqualByComparingTo("660.00");
    }

    @Test
    void validOrderEnforcesExactMonetaryTotals() {
        OrderItem item = new OrderItem("m-1", "Margherita", 2, new BigDecimal("250.00"));
        Order order = new Order(
                EntityId.generate(), EntityId.generate(), EntityId.generate(),
                OrderStatus.PLACED, "12 MG Road", "INR", List.of(item),
                new BigDecimal("500.00"), new BigDecimal("30.00"), new BigDecimal("25.00"),
                new BigDecimal("555.00"), NOW, NOW, NOW);

        assertThat(order.getTotalAmount()).isEqualByComparingTo("555.00");
    }

    @Test
    void mismatchedTotalThrows() {
        OrderItem item = new OrderItem("m-1", "Margherita", 2, new BigDecimal("250.00"));
        assertThatThrownBy(() -> new Order(
                EntityId.generate(), EntityId.generate(), EntityId.generate(),
                OrderStatus.PLACED, "12 MG Road", "INR", List.of(item),
                new BigDecimal("500.00"), new BigDecimal("30.00"), new BigDecimal("25.00"),
                new BigDecimal("999.00"), NOW, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void emptyItemsOrInvalidCurrencyThrows() {
        OrderItem item = new OrderItem("m-1", "Margherita", 1, new BigDecimal("100.00"));
        assertThatThrownBy(() -> new Order(
                EntityId.generate(), EntityId.generate(), EntityId.generate(),
                OrderStatus.PLACED, "12 MG Road", "INR", List.of(),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                NOW, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new Order(
                EntityId.generate(), EntityId.generate(), EntityId.generate(),
                OrderStatus.PLACED, "12 MG Road", "inr", List.of(item),
                new BigDecimal("100.00"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("100.00"), NOW, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
