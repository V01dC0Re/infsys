package com.infsys.assistant.api;

import com.infsys.assistant.application.AssistantException;
import com.infsys.assistant.application.AssistantService;
import com.infsys.assistant.application.AssistantService.AssistantToolInfo;
import com.infsys.assistant.application.AssistantService.ChatRequest;
import com.infsys.assistant.application.AssistantService.ChatResponse;
import com.infsys.assistant.application.AssistantService.LlmConfig;
import com.infsys.common.api.ApiExceptionHandler.ErrorResponse;
import com.infsys.identity.application.TutorContext;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/assistant")
public class AssistantController {
    private static final String HEADER_BASE_URL = "X-LLM-Base-Url";
    private static final String HEADER_API_KEY = "X-LLM-Api-Key";
    private static final String HEADER_MODEL = "X-LLM-Model";

    private final AssistantService assistantService;
    private final TutorContext tutorContext;

    public AssistantController(AssistantService assistantService, TutorContext tutorContext) {
        this.assistantService = assistantService;
        this.tutorContext = tutorContext;
    }

    @GetMapping("/tools")
    public ToolsResponse listTools() {
        return new ToolsResponse(assistantService.availableTools());
    }

    @PostMapping("/chat")
    public ChatResponse chat(
            @RequestHeader(value = HEADER_BASE_URL, required = false) String baseUrl,
            @RequestHeader(value = HEADER_API_KEY, required = false) String apiKey,
            @RequestHeader(value = HEADER_MODEL, required = false) String model,
            @RequestBody ChatRequest request) {
        var config = new LlmConfig(baseUrl, apiKey, model);
        return assistantService.chat(tutorContext.tutorId(), config, request);
    }

    @ExceptionHandler(AssistantException.class)
    ResponseEntity<ErrorResponse> handleAssistantError(AssistantException exception) {
        return ResponseEntity.status(HttpStatus.valueOf(exception.getStatusCode()))
                .body(new ErrorResponse(exception.getCode(), exception.getMessage(), Map.of()));
    }

    public record ToolsResponse(List<AssistantToolInfo> tools) {
    }
}
