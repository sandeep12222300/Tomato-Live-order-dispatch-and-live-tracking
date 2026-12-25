package com.tomatolive.support.application.port;

import java.util.Map;

/**
 * Immutable structured output returned by a read-only support tool.
 */
public record SupportToolResult(
        String toolName,
        boolean available,
        Map<String, Object> facts,
        String reason) {

    public SupportToolResult {
        facts = facts == null ? Map.of() : Map.copyOf(facts);
    }
}
