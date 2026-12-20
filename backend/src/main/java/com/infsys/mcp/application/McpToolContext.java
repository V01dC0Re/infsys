package com.infsys.mcp.application;

import java.util.Set;

/**
 * Преподаватель и права токена, под которым выполняется вызов MCP-инструмента.
 */
public record McpToolContext(long tutorId, long tokenId, Set<String> allowedTools) {
    public McpToolContext {
        allowedTools = Set.copyOf(allowedTools);
    }
}
