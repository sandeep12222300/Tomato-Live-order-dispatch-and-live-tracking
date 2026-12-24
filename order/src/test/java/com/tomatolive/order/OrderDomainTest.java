package com.tomatolive.order;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.order.domain.model.Order;
import com.tomatolive.order.domain.model.OrderItem;
import com.tomatolive.order.domain.model.OrderStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderDomainTest {

    private static final Instant NOW = Instant.parse("2026-12-24T07:00:00Z");

    @Test
    void orderStatusAllowsValidForwardTransitionsAndBlocksTerminal() {
        assertThat(OrderStatus.PENDING.canTransitionTo(OrderStatus.CONFIRMED)).isTrue();
        assertThat(OrderStatus.PENDING.canTransitionTo(OrderStatus.DELIVERED)).isFalse();
        assertThat(OrderStatus.DELIVERED.isTerminal()).isTrue();
        assertThat(OrderStatus.CANCELLED.canTransitionTo(OrderStatus.CONFIRMED)).isFalse();
    }

    @Test
    void validOrderEnforcesExactMonetaryTotals() {
        OrderItem item = new OrderItem("m-1", "Margherita", 2, new BigDecimal("250.00"));
        Order order = new Order(
                EntityId.generate(), EntityId.generate(), EntityId.generate(),
                OrderStatus.PENDING, "12 MG Road", "INR", List.of(item),
                new BigDecimal("500.00"), new BigDecimal("40.00"), new BigDecimal("25.00"),
                new BigDecimal("565.00"), NOW, NOW, NOW);

        assertThat(order.getTotalAmount()).isEqualByComparingTo("565.00");
    }

    @Test
    void mismatchedTotalThrows() {
        OrderItem item = new OrderItem("m-1", "Margherita", 2, new BigDecimal("250.00"));
        assertThatThrownBy(() -> new Order(
                EntityId.generate(), EntityId.generate(), EntityId.generate(),
                OrderStatus.PENDING, "12 MG Road", "INR", List.of(item),
                new BigDecimal("500.00"), new BigDecimal("40.00"), new BigDecimal("25.00"),
                new BigDecimal("999.00"), NOW, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void emptyItemsOrInvalidCurrencyThrows() {
        OrderItem item = new OrderItem("m-1", "Margherita", 1, new BigDecimal("100.00"));
        assertThatThrownBy(() -> new Order(
                EntityId.generate(), EntityId.generate(), EntityId.generate(),
                OrderStatus.PENDING, "12 MG Road", "INR", List.of(),
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                NOW, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new Order(
                EntityId.generate(), EntityId.generate(), EntityId.generate(),
                OrderStatus.PENDING, "12 MG Road", "inr", List.of(item),
                new BigDecimal("100.00"), BigDecimal.ZERO, BigDecimal.ZERO,
                new BigDecimal("100.00"), NOW, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
