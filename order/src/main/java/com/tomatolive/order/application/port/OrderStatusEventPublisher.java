package com.tomatolive.order.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.order.domain.model.OrderStatus;

import java.time.Instant;

/**
 * Outbound port notified after an order status change commits.
 */
public interface OrderStatusEventPublisher {

    void publishOrderStatusChanged(EntityId orderId, OrderStatus newStatus, Instant occurredAt);
}
