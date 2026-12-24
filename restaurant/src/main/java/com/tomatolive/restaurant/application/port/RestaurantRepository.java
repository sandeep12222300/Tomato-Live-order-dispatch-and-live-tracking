package com.tomatolive.restaurant.application.port;

import com.tomatolive.common.domain.model.EntityId;
import com.tomatolive.restaurant.domain.model.Restaurant;

import java.util.List;
import java.util.Optional;

/**
 * Outbound port: restaurant persistence.
 */
public interface RestaurantRepository {

    Restaurant save(Restaurant restaurant);

    Optional<Restaurant> findById(EntityId id);

    List<Restaurant> findAllOpen();
}
