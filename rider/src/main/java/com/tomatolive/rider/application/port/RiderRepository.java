package com.tomatolive.rider.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.rider.domain.model.Rider;
import com.tomatolive.rider.domain.model.RiderStatus;

import java.util.List;
import java.util.Optional;

/**
 * Outbound port: rider persistence.
 */
public interface RiderRepository {

    Rider save(Rider rider);

    Optional<Rider> findById(EntityId id);

    List<Rider> findByStatus(RiderStatus status);
}
