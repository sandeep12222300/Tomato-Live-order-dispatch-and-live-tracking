package com.tomatolive.support.application.service;

import com.tomatolive.common.domain.exception.AccessDeniedException;
import com.tomatolive.support.application.port.SupportTool;
import com.tomatolive.support.application.port.SupportToolResult;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Explicit allowlist registry of read-only support tools.
 * Blocks execution of any unregistered tool name.
 */
public class SupportToolRegistry {

    private final Map<String, SupportTool> tools;

    public SupportToolRegistry(List<SupportTool> registeredTools) {
        Map<String, SupportTool> map = new LinkedHashMap<>();
        if (registeredTools != null) {
            for (SupportTool tool : registeredTools) {
                map.put(tool.name(), tool);
            }
        }
        this.tools = Collections.unmodifiableMap(map);
    }

    public SupportToolResult execute(String toolName, UUID orderId) {
        SupportTool tool = tools.get(toolName);
        if (tool == null) {
            throw new AccessDeniedException("Tool is not registered in SupportToolRegistry: " + toolName);
        }
        return tool.execute(orderId);
    }

    public List<String> registeredToolNames() {
        return List.copyOf(tools.keySet());
    }

    public Map<String, String> describeTools() {
        Map<String, String> descriptions = new LinkedHashMap<>();
        for (SupportTool tool : tools.values()) {
            descriptions.put(tool.name(), tool.description());
        }
        return descriptions;
    }
}
