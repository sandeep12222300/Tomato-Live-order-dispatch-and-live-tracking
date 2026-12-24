package com.tomatolive.order.application.service;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.order.domain.model.OrderActorRole;

/**
 * Authenticated caller identity passed from the security layer into the order module.
 */
public record CurrentActor(EntityId userId, OrderActorRole role) {
}
