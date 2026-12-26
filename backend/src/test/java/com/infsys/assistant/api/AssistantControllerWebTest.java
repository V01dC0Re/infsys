package com.infsys.assistant.api;

import com.infsys.assistant.application.AssistantException;
import com.infsys.assistant.application.AssistantService;
import com.infsys.assistant.application.AssistantService.AssistantToolInfo;
import com.infsys.assistant.application.AssistantService.ChatResponse;
import com.infsys.assistant.application.AssistantService.LlmConfig;
import com.infsys.common.api.ApiExceptionHandler;
import com.infsys.common.config.SecurityConfig;
import com.infsys.identity.application.TutorContext;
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

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = AssistantController.class)
@Import({ApiExceptionHandler.class, SecurityConfig.class})
@WithMockUser
class AssistantControllerWebTest {
    @Autowired private MockMvc mockMvc;
    @MockBean private AssistantService assistantService;
    @MockBean private TutorContext tutorContext;

    @BeforeEach
    void setUp() {
        when(tutorContext.tutorId()).thenReturn(1L);
    }

    @Test
    void returnsCuratedToolsList() throws Exception {
        when(assistantService.availableTools()).thenReturn(List.of(
                new AssistantToolInfo("list_students", "Список учеников", McpToolGroup.READ, false),
                new AssistantToolInfo("cancel_lesson", "Отменить занятие", McpToolGroup.WRITE, true)));

        mockMvc.perform(get("/api/v1/assistant/tools"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tools[0].name").value("list_students"))
                .andExpect(jsonPath("$.tools[0].requiresConfirmation").value(false))
                .andExpect(jsonPath("$.tools[1].name").value("cancel_lesson"))
                .andExpect(jsonPath("$.tools[1].requiresConfirmation").value(true));
    }

    @Test
    void forwardsHeadersAndReturnsChatResponse() throws Exception {
        when(assistantService.chat(
                eq(1L),
                eq(new LlmConfig("https://api.openai.com/v1", "sk-demo", "gpt-4o-mini")),
                any()))
                .thenReturn(new ChatResponse("Привет!", List.of(), false, null));

        mockMvc.perform(post("/api/v1/assistant/chat")
                        .header("X-LLM-Base-Url", "https://api.openai.com/v1")
                        .header("X-LLM-Api-Key", "sk-demo")
                        .header("X-LLM-Model", "gpt-4o-mini")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"messages":[{"role":"user","content":"Привет"}],"timezone":"Europe/Moscow"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reply").value("Привет!"))
                .andExpect(jsonPath("$.dataChanged").value(false));
    }

    @Test
    void returns502ForUpstreamAuthError() throws Exception {
        when(assistantService.chat(eq(1L), any(), any()))
                .thenThrow(new AssistantException(502, "LLM_AUTH_ERROR",
                        "API-ключ отклонён провайдером (401)."));

        mockMvc.perform(post("/api/v1/assistant/chat")
                        .header("X-LLM-Base-Url", "https://api.openai.com/v1")
                        .header("X-LLM-Api-Key", "bad")
                        .header("X-LLM-Model", "gpt-4o-mini")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"messages":[{"role":"user","content":"Привет"}]}
                                """))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.code").value("LLM_AUTH_ERROR"))
                .andExpect(jsonPath("$.message").value("API-ключ отклонён провайдером (401)."));
    }

    @Test
    void returns400WhenConfigMissing() throws Exception {
        when(assistantService.chat(eq(1L), eq(new LlmConfig(null, null, null)), any()))
                .thenThrow(new AssistantException(400, "BAD_REQUEST",
                        "Укажите Base URL провайдера в настройках помощника."));

        mockMvc.perform(post("/api/v1/assistant/chat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"messages":[{"role":"user","content":"Привет"}]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));
    }
}
