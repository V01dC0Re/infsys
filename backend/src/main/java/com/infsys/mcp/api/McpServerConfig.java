package com.infsys.mcp.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.infsys.common.application.ApiError;
import com.infsys.common.application.ApiErrors;
import com.infsys.mcp.application.McpArguments;
import com.infsys.mcp.application.McpTokenService;
import com.infsys.mcp.application.McpToolCatalog;
import com.infsys.mcp.application.McpToolContext;
import com.infsys.mcp.application.McpToolDefinition;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

import java.util.List;
import java.util.Map;

/**
 * MCP-эндпоинт {@code /mcp} (Streamable HTTP) поверх существующего
 * монолита: инструменты вызывают те же application-сервисы, что и REST.
 */
@Configuration
public class McpServerConfig {
    private static final Logger log = LoggerFactory.getLogger(McpServerConfig.class);
    private static final String TRANSPORT_CONTEXT_KEY = "infsys.mcp.toolContext";
    private static final String MCP_ENDPOINT = "/mcp";

    @Bean
    FilterRegistrationBean<McpTokenAuthFilter> mcpTokenAuthFilter(McpTokenService tokenService,
                                                                 ObjectMapper objectMapper) {
        var registration = new FilterRegistrationBean<>(
                new McpTokenAuthFilter(tokenService, objectMapper));
        registration.addUrlPatterns(MCP_ENDPOINT);
        registration.setName("mcpTokenAuthFilter");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }

    @Bean
    ServletRegistrationBean<HttpServletStreamableServerTransportProvider> mcpServletRegistration() {
        var transport = HttpServletStreamableServerTransportProvider.builder()
                .mcpEndpoint(MCP_ENDPOINT)
                .contextExtractor(request -> {
                    var context = request.getAttribute(McpTokenAuthFilter.CONTEXT_ATTRIBUTE);
                    if (context instanceof McpToolContext toolContext) {
                        return McpTransportContext.create(Map.of(TRANSPORT_CONTEXT_KEY, toolContext));
                    }
                    return McpTransportContext.EMPTY;
                })
                .build();
        var registration = new ServletRegistrationBean<>(transport, MCP_ENDPOINT);
        registration.setName("mcpEndpoint");
        registration.setLoadOnStartup(1);
        return registration;
    }

    @Bean(destroyMethod = "close")
    McpSyncServer mcpServer(ServletRegistrationBean<HttpServletStreamableServerTransportProvider> mcpServletRegistration,
                            McpToolCatalog catalog,
                            ObjectMapper objectMapper,
                            @Value("${app.time-zone:Europe/Moscow}") String timeZone) {
        var transport = mcpServletRegistration.getServlet();
        var toolSpecifications = catalog.tools().stream()
                .map(definition -> toolSpecification(definition, objectMapper))
                .toList();
        return McpServer.sync(transport)
                .serverInfo("infsys-tutor", "1.0.0")
                .instructions(instructions(timeZone))
                .tools(toolSpecifications)
                .addToolFilter((transportContext, tool) -> {
                    var context = contextOf(transportContext);
                    return context != null && catalog.find(tool.name()).filter(item -> item.isAllowed(context)).isPresent();
                })
                .build();
    }

    private static McpServerFeatures.SyncToolSpecification toolSpecification(McpToolDefinition definition,
                                                                             ObjectMapper objectMapper) {
        var tool = McpSchema.Tool.builder(definition.name(), definition.inputSchema())
                .title(definition.title())
                .description(definition.description())
                .annotations(McpSchema.ToolAnnotations.builder()
                        .title(definition.title())
                        .readOnlyHint(definition.readOnly())
                        .destructiveHint(!definition.readOnly())
                        .idempotentHint(false)
                        .openWorldHint(false)
                        .build())
                .build();
        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> callTool(definition, exchange, request, objectMapper))
                .build();
    }

    private static McpSchema.CallToolResult callTool(McpToolDefinition definition,
                                                     McpSyncServerExchange exchange,
                                                     McpSchema.CallToolRequest request,
                                                     ObjectMapper objectMapper) {
        try {
            var context = contextOf(exchange.transportContext());
            if (context == null) {
                return errorResult(objectMapper, ApiError.of(
                        "UNAUTHORIZED", "Требуется действующий токен MCP"));
            }
            if (!definition.isAllowed(context)) {
                return errorResult(objectMapper, ApiError.of(
                        "TOOL_NOT_ENABLED", "Инструмент отключён для этого токена: " + definition.name()));
            }
            var result = definition.handler().handle(context, request.arguments());
            return McpSchema.CallToolResult.builder()
                    .addTextContent(objectMapper.writeValueAsString(result))
                    .isError(false)
                    .build();
        } catch (McpArguments.McpArgumentException exception) {
            return errorResult(objectMapper, exception.getError());
        } catch (Exception exception) {
            var translated = ApiErrors.translate(exception);
            if (translated != null) {
                return errorResult(objectMapper, translated);
            }
            log.error("MCP tool {} failed", definition.name(), exception);
            return errorResult(objectMapper, ApiError.of("INTERNAL_ERROR", "Внутренняя ошибка сервера"));
        }
    }

    private static McpSchema.CallToolResult errorResult(ObjectMapper objectMapper, ApiError error) {
        String body;
        try {
            body = objectMapper.writeValueAsString(error);
        } catch (Exception ignored) {
            body = "{\"code\":\"" + error.code() + "\",\"message\":\"" + error.message().replace("\"", "'")
                    + "\",\"fieldErrors\":{}}";
        }
        return McpSchema.CallToolResult.builder()
                .addTextContent(body)
                .isError(true)
                .build();
    }

    private static McpToolContext contextOf(McpTransportContext transportContext) {
        if (transportContext == null) {
            return null;
        }
        var value = transportContext.get(TRANSPORT_CONTEXT_KEY);
        return value instanceof McpToolContext context ? context : null;
    }

    private static String instructions(String timeZone) {
        return "Органайзер репетитора. Часовой пояс преподавателя: " + timeZone + ". "
                + "Даты и время передавай в ISO-8601 со смещением, например 2026-12-21T10:00:00+03:00; "
                + "для daily_preparation дату — как YYYY-MM-DD. "
                + "У сгруппированных инструментов указывай operation.action; токен может разрешать лишь часть действий. "
                + "Перед изменением занятия получи его актуальную version через list_lessons "
                + "или daily_preparation: при устаревшей версии вернётся VERSION_CONFLICT.";
    }
}
