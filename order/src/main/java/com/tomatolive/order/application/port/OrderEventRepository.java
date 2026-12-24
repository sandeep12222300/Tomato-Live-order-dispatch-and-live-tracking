package com.tomatolive.order.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.order.domain.model.OrderEvent;

import java.util.List;

/**
 * Outbound port: append-only order event persistence for auditing.
 */
public interface OrderEventRepository {

    void save(OrderEvent event);

    List<OrderEvent> findByOrderId(EntityId orderId);
}
