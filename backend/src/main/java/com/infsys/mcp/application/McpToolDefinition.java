package com.infsys.mcp.application;

import java.util.Map;

public record McpToolDefinition(
        String name,
        String title,
        String description,
        McpToolGroup group,
        Map<String, Object> inputSchema,
        McpToolHandler handler) {

    public boolean readOnly() {
        return group == McpToolGroup.READ;
    }

    public McpToolInfo info() {
        return new McpToolInfo(name, title, description, group);
    }

    @FunctionalInterface
    public interface McpToolHandler {
        Object handle(McpToolContext context, Map<String, Object> arguments);
    }

    public record McpToolInfo(String name, String title, String description, McpToolGroup group) {
    }
}
