package com.infsys.mcp.application;

import java.util.Map;
import java.util.Set;

public record McpToolDefinition(
        String name,
        String title,
        String description,
        McpToolGroup group,
        Map<String, Object> inputSchema,
        McpToolHandler handler,
        Set<String> permissions) {

    public McpToolDefinition(String name, String title, String description, McpToolGroup group,
                             Map<String, Object> inputSchema, McpToolHandler handler) {
        this(name, title, description, group, inputSchema, handler, Set.of(name));
    }

    public boolean isAllowed(McpToolContext context) {
        return permissions.stream().anyMatch(context.allowedTools()::contains);
    }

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

    public record McpToolInfo(String name, String title, String description, McpToolGroup group,
                              String toolName, String action) {
        public McpToolInfo(String name, String title, String description, McpToolGroup group) {
            this(name, title, description, group, name, null);
        }
    }
}
