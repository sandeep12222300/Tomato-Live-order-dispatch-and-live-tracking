package com.tomatolive.support.application.port;

import java.util.UUID;

/**
 * Explicitly registered read-only tool exposed to the AI support orchestrator.
 * Implementations must never modify orders, payments, assignments, or rider locations.
 */
public interface SupportTool {

    String name();

    String description();

    SupportToolResult execute(UUID orderId);
}
