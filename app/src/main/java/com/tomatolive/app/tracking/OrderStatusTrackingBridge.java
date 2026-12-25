package com.tomatolive.app.tracking;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.order.application.port.OrderStatusEventPublisher;
import com.tomatolive.order.domain.model.OrderStatus;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Bridges committed order status changes into real-time SSE tracking events.
 */
@Component
public class OrderStatusTrackingBridge implements OrderStatusEventPublisher {

    private final OrderTrackingService trackingService;

    public OrderStatusTrackingBridge(OrderTrackingService trackingService) {
        this.trackingService = trackingService;
    }

    @Override
    public void publishOrderStatusChanged(EntityId orderId, OrderStatus newStatus, Instant occurredAt) {
        trackingService.publishOrderStatus(orderId.value(), newStatus.name(), occurredAt);
    }
}
