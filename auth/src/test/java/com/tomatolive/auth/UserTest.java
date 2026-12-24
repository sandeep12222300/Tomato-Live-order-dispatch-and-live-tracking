package com.tomatolive.auth;

import com.tomatolive.auth.domain.model.Role;
import com.tomatolive.auth.domain.model.User;
import com.tomatolive.common.domain.model.EntityId;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserTest {

    private static final Instant NOW = Instant.parse("2026-12-24T07:00:00Z");

    @Test
    void emailIsNormalizedToLowerCase() {
        User user = new User(EntityId.generate(), "  Alice@Example.COM ", "hashed", Role.CUSTOMER, true, NOW, NOW);
        assertThat(user.getEmail()).isEqualTo("alice@example.com");
    }

    @Test
    void blankEmailThrows() {
        assertThatThrownBy(() -> new User(
                EntityId.generate(), "   ", "hashed", Role.CUSTOMER, true, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void blankPasswordHashThrows() {
        assertThatThrownBy(() -> new User(
                EntityId.generate(), "a@b.com", "", Role.CUSTOMER, true, NOW, NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
