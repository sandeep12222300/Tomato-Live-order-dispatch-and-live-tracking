package com.tomatolive.support.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.support.domain.model.SupportTicket;

import java.util.List;
import java.util.Optional;

/**
 * Outbound port: support ticket persistence.
 */
public interface SupportTicketRepository {

    SupportTicket save(SupportTicket ticket);

    Optional<SupportTicket> findById(EntityId id);

    List<SupportTicket> findByCustomerId(EntityId customerId);
}
