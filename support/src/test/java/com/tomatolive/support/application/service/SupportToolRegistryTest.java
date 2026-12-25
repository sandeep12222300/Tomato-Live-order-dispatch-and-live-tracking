package com.tomatolive.support.application.service;

import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.support.application.port.SupportTool;
import com.tomatolive.support.application.port.SupportToolResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SupportToolRegistryTest {

    @Test
    void executesRegisteredReadOnlyToolAndDescribesAllowlist() {
        SupportTool fakeTool = new SupportTool() {
            @Override
            public String name() {
                return "order_lookup";
            }

            @Override
            public String description() {
                return "Reads order facts";
            }

            @Override
            public SupportToolResult execute(UUID orderId) {
                return new SupportToolResult(name(), true, Map.of("orderId", orderId.toString()), null);
            }
        };

        SupportToolRegistry registry = new SupportToolRegistry(List.of(fakeTool));
        UUID orderId = UUID.randomUUID();

        SupportToolResult result = registry.execute("order_lookup", orderId);

        assertThat(result.available()).isTrue();
        assertThat(result.facts()).containsEntry("orderId", orderId.toString());
        assertThat(registry.registeredToolNames()).containsExactly("order_lookup");
        assertThat(registry.describeTools()).containsEntry("order_lookup", "Reads order facts");
    }

    @Test
    void blocksUnregisteredToolExecution() {
        SupportToolRegistry registry = new SupportToolRegistry(List.of());
        UUID orderId = UUID.randomUUID();

        assertThatThrownBy(() -> registry.execute("cancel_order", orderId))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessageContaining("cancel_order");
    }
}
