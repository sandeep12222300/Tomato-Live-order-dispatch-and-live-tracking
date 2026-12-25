package com.tomatolive.order.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.order.domain.model.OrderStatus;

import java.time.Instant;

/**
 * Outbound port synchronizing rider assignments, rider capacity, and pending offers
 * within the same database transaction as an order status transition.
 */
public interface OrderAssignmentSyncPort {

    void onOrderStatusChanged(EntityId orderId, OrderStatus newStatus, Instant occurredAt);
}
