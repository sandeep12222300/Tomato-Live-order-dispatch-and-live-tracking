package com.tomatolive.order;

import com.tomatolive.order.domain.model.OrderItem;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderItemTest {

    @Test
    void lineTotalIsQuantityTimesUnitPrice() {
        OrderItem item = new OrderItem("item-1", "Burger", 3, new BigDecimal("5.00"));
        assertThat(item.lineTotal()).isEqualByComparingTo("15.00");
    }

    @Test
    void zeroQuantityThrows() {
        assertThatThrownBy(() -> new OrderItem("item-1", "Burger", 0, new BigDecimal("5.00")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void negativeUnitPriceThrows() {
        assertThatThrownBy(() -> new OrderItem("item-1", "Burger", 1, new BigDecimal("-1.00")))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
