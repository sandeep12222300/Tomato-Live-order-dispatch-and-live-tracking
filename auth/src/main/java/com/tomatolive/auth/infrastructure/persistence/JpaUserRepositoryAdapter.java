package com.tomatolive.auth.infrastructure.persistence;

import com.tomatolive.auth.application.port.UserRepository;
import com.tomatolive.auth.domain.model.User;
import com.tomatolive.common.domain.model.EntityId;
import org.springframework.stereotype.Repository;

import java.util.Optional;

/**
 * JPA adapter implementing {@link UserRepository}.
 */
@Repository
public class JpaUserRepositoryAdapter implements UserRepository {

    private final SpringDataUserJpaRepository jpaRepository;

    public JpaUserRepositoryAdapter(SpringDataUserJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public User save(User user) {
        UserEntity saved = jpaRepository.save(toEntity(user));
        return toDomain(saved);
    }

    @Override
    public Optional<User> findById(EntityId id) {
        return jpaRepository.findById(id.value()).map(JpaUserRepositoryAdapter::toDomain);
    }

    @Override
    public Optional<User> findByEmail(String email) {
        return jpaRepository.findByEmailIgnoreCase(email).map(JpaUserRepositoryAdapter::toDomain);
    }

    @Override
    public boolean existsByEmail(String email) {
        return jpaRepository.existsByEmailIgnoreCase(email);
    }

    private static UserEntity toEntity(User user) {
        return new UserEntity(
                user.getId().value(),
                user.getEmail(),
                user.getPasswordHash(),
                user.getRole(),
                user.isActive(),
                user.getCreatedAt(),
                user.getUpdatedAt());
    }

    private static User toDomain(UserEntity entity) {
        return new User(
                EntityId.of(entity.getId()),
                entity.getEmail(),
                entity.getPasswordHash(),
                entity.getRole(),
                entity.isActive(),
                entity.getCreatedAt(),
                entity.getUpdatedAt());
    }
}
