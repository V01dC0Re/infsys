package com.infsys.mcp.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.infsys.mcp.application.McpTokenService;
import com.infsys.mcp.application.McpToolContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class McpTokenAuthFilterTest {
    @Mock private McpTokenService tokenService;

    private McpTokenAuthFilter filter;
    private McpToolContext context;

    @BeforeEach
    void setUp() {
        filter = new McpTokenAuthFilter(tokenService, new ObjectMapper());
        context = new McpToolContext(1L, 2L, Set.of("list_students"));
    }

    @Test
    void rejectsMissingOrInvalidBearerTokenWithJson401() throws Exception {
        var request = new MockHttpServletRequest("POST", "/mcp");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(response.getContentAsString()).contains("\"code\":\"UNAUTHORIZED\"");
        assertThat(chain.getRequest()).isNull();

        when(tokenService.authenticate("bad")).thenReturn(Optional.empty());
        var withBadToken = new MockHttpServletRequest("POST", "/mcp");
        withBadToken.addHeader("Authorization", "Bearer bad");
        var badResponse = new MockHttpServletResponse();
        filter.doFilter(withBadToken, badResponse, new MockFilterChain());
        assertThat(badResponse.getStatus()).isEqualTo(401);
    }

    @Test
    void putsTutorContextIntoRequestAttributeAndContinues() throws Exception {
        when(tokenService.authenticate("mcp_secret")).thenReturn(Optional.of(context));
        var request = new MockHttpServletRequest("POST", "/mcp");
        request.addHeader("Authorization", "Bearer mcp_secret");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(request.getAttribute(McpTokenAuthFilter.CONTEXT_ATTRIBUTE)).isEqualTo(context);
        assertThat(chain.getRequest()).isSameAs(request);
    }
}
