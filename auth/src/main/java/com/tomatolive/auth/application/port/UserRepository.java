package com.tomatolive.auth.application.port;

import com.tomatolive.auth.domain.model.User;
import com.tomatolive.common.domain.model.EntityId;

import java.util.Optional;

/**
 * Outbound port: authentication user persistence.
 */
public interface UserRepository {

    User save(User user);

    Optional<User> findById(EntityId id);

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);
}
