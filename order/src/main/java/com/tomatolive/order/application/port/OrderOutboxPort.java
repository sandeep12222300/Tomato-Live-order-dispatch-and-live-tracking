package com.tomatolive.order.application.port;

import com.tomatolive.order.domain.model.Order;

import java.time.Instant;

/**
 * Outbound port: transactional outbox writer for order domain events.
 */
public interface OrderOutboxPort {

    void publishOrderReady(Order order, Instant occurredAt);
}
