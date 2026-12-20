package com.infsys.mcp.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.infsys.common.application.ApiError;
import com.infsys.mcp.application.McpTokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Bearer-авторизация MCP-эндпоинта. Не зависит от браузерной сессии:
 * принимает только {@code Authorization: Bearer mcp_...}, находит владельца
 * токена и кладёт его контекст в атрибут запроса для транспорта MCP.
 */
public class McpTokenAuthFilter extends OncePerRequestFilter {
    public static final String CONTEXT_ATTRIBUTE = McpTokenAuthFilter.class.getName() + ".context";
    private static final String BEARER_PREFIX = "Bearer ";

    private final McpTokenService tokenService;
    private final ObjectMapper objectMapper;

    public McpTokenAuthFilter(McpTokenService tokenService, ObjectMapper objectMapper) {
        this.tokenService = tokenService;
        this.objectMapper = objectMapper;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        var token = extractBearerToken(request.getHeader(HttpHeaders.AUTHORIZATION));
        var context = tokenService.authenticate(token);
        if (context.isEmpty()) {
            writeUnauthorized(response);
            return;
        }
        request.setAttribute(CONTEXT_ATTRIBUTE, context.get());
        filterChain.doFilter(request, response);
    }

    private static String extractBearerToken(String header) {
        if (header == null || !header.regionMatches(true, 0, BEARER_PREFIX, 0, BEARER_PREFIX.length())) {
            return null;
        }
        return header.substring(BEARER_PREFIX.length()).trim();
    }

    private void writeUnauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(response.getWriter(), new ApiError(
                "UNAUTHORIZED",
                "Укажите действующий токен MCP в заголовке Authorization: Bearer <токен>",
                Map.of()));
    }
}
