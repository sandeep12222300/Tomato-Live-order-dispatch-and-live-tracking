package com.tomatolive.dispatch.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.dispatch.domain.model.DispatchOffer;
import com.tomatolive.dispatch.domain.model.OfferStatus;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Repository port for dispatch offers.
 */
public interface DispatchOfferRepository {

    DispatchOffer save(DispatchOffer offer);

    Optional<DispatchOffer> findById(EntityId id);

    Optional<DispatchOffer> findByIdForUpdate(EntityId id);

    List<DispatchOffer> findByRiderId(EntityId riderId);

    List<DispatchOffer> findByRiderIdAndStatus(EntityId riderId, OfferStatus status);

    List<DispatchOffer> findPendingExpiredForUpdate(Instant databaseNow);

    Set<EntityId> findOfferedRiderIdsForOrder(EntityId orderId);

    boolean hasPendingOfferForOrder(EntityId orderId);

    int cancelOtherPendingOffers(EntityId orderId, EntityId acceptedOfferId, Instant updatedAt);
}
