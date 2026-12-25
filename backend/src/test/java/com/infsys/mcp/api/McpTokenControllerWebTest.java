package com.infsys.mcp.api;

import com.infsys.common.api.ApiExceptionHandler;
import com.infsys.common.config.SecurityConfig;
import com.infsys.identity.application.TutorContext;
import com.infsys.mcp.application.McpTokenService;
import com.infsys.mcp.application.McpTokenService.CreatedMcpToken;
import com.infsys.mcp.application.McpTokenService.McpTokenView;
import com.infsys.mcp.application.McpToolCatalog;
import com.infsys.mcp.application.McpToolDefinition.McpToolInfo;
import com.infsys.mcp.application.McpToolGroup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = McpTokenController.class)
@Import({ApiExceptionHandler.class, SecurityConfig.class})
@WithMockUser
class McpTokenControllerWebTest {
    @Autowired private MockMvc mockMvc;
    @MockBean private McpTokenService tokenService;
    @MockBean private McpToolCatalog catalog;
    @MockBean private TutorContext tutorContext;

    @BeforeEach
    void setUp() {
        when(tutorContext.tutorId()).thenReturn(1L);
    }

    @Test
    void listsTokensWithoutSecrets() throws Exception {
        when(tokenService.listTokens(1L)).thenReturn(List.of(new McpTokenView(
                5L, "Ноутбук", "mcp_abcdefgh", List.of("list_students"), false,
                Instant.parse("2026-12-20T10:00:00Z"), null)));

        mockMvc.perform(get("/api/v1/mcp/tokens"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokens[0].id").value(5))
                .andExpect(jsonPath("$.tokens[0].tokenPrefix").value("mcp_abcdefgh"))
                .andExpect(jsonPath("$.tokens[0].allowedTools[0]").value("list_students"))
                .andExpect(jsonPath("$.tokens[0].token").doesNotExist());
    }

    @Test
    void createsTokenAndReturnsSecretOnce() throws Exception {
        when(tokenService.createToken(1L, "Ноутбук", List.of("list_students")))
                .thenReturn(new CreatedMcpToken("mcp_secret-value", new McpTokenView(
                        7L, "Ноутбук", "mcp_secret-v", List.of("list_students"), false,
                        Instant.parse("2026-12-20T10:00:00Z"), null)));

        mockMvc.perform(post("/api/v1/mcp/tokens")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Ноутбук", "allowedTools": ["list_students"]}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.token").value("mcp_secret-value"));
    }

    @Test
    void validatesRequestAndDomainErrors() throws Exception {
        mockMvc.perform(post("/api/v1/mcp/tokens")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": " ", "allowedTools": []}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.name").exists());

        when(tokenService.createToken(1L, "Клиент", List.of("nope")))
                .thenThrow(new IllegalArgumentException("Неизвестные инструменты: nope"));

        mockMvc.perform(post("/api/v1/mcp/tokens")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Клиент", "allowedTools": ["nope"]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.message").value("Неизвестные инструменты: nope"));
    }

    @Test
    void patchesRevokesAndDeletesToken() throws Exception {
        when(tokenService.updateToken(1L, 7L, null, null, true))
                .thenReturn(new McpTokenView(7L, "Ноутбук", "mcp_secret-v",
                        List.of("list_students"), true,
                        Instant.parse("2026-12-20T10:00:00Z"), null));

        mockMvc.perform(patch("/api/v1/mcp/tokens/7")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"revoked\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revoked").value(true))
                .andExpect(jsonPath("$.token").doesNotExist());

        mockMvc.perform(delete("/api/v1/mcp/tokens/7"))
                .andExpect(status().isNoContent());
        verify(tokenService).deleteToken(1L, 7L);
    }

    @Test
    void returnsToolCatalogForCheckboxes() throws Exception {
        when(catalog.catalog()).thenReturn(List.of(
                new McpToolInfo("list_students", "Список учеников", "Описание", McpToolGroup.READ),
                new McpToolInfo("create_lesson", "Создать занятие", "Описание", McpToolGroup.WRITE)));

        mockMvc.perform(get("/api/v1/mcp/tools"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tools[0].name").value("list_students"))
                .andExpect(jsonPath("$.tools[0].group").value("READ"))
                .andExpect(jsonPath("$.tools[1].group").value("WRITE"));
    }
}
