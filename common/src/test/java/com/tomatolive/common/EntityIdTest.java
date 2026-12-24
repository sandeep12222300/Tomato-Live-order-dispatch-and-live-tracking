package com.tomatolive.common;

import com.tomatolive.common.domain.model.EntityId;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EntityIdTest {

    @Test
    void generateProducesUniqueIds() {
        assertThat(EntityId.generate()).isNotEqualTo(EntityId.generate());
    }

    @Test
    void ofStringRoundTrips() {
        UUID uuid = UUID.randomUUID();
        EntityId id = EntityId.of(uuid.toString());
        assertThat(id.value()).isEqualTo(uuid);
    }

    @Test
    void nullValueThrows() {
        assertThatThrownBy(() -> new EntityId(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
