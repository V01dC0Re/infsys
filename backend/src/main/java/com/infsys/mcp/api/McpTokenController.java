package com.infsys.mcp.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.infsys.identity.application.TutorContext;
import com.infsys.mcp.application.McpTokenService;
import com.infsys.mcp.application.McpTokenService.McpTokenView;
import com.infsys.mcp.application.McpToolCatalog;
import com.infsys.mcp.application.McpToolDefinition.McpToolInfo;
import com.infsys.mcp.application.McpToolGroup;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1/mcp")
public class McpTokenController {
    private final McpTokenService tokenService;
    private final McpToolCatalog catalog;
    private final TutorContext tutorContext;

    public McpTokenController(McpTokenService tokenService,
                              McpToolCatalog catalog,
                              TutorContext tutorContext) {
        this.tokenService = tokenService;
        this.catalog = catalog;
        this.tutorContext = tutorContext;
    }

    @GetMapping("/tokens")
    public TokensResponse listTokens() {
        var tokens = tokenService.listTokens(tutorContext.tutorId()).stream()
                .map(token -> McpTokenDto.from(token, null))
                .toList();
        return new TokensResponse(tokens);
    }

    @PostMapping("/tokens")
    public ResponseEntity<McpTokenDto> createToken(@Valid @RequestBody CreateTokenRequest request) {
        var created = tokenService.createToken(tutorContext.tutorId(), request.name(), request.allowedTools());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(McpTokenDto.from(created.view(), created.token()));
    }

    @PatchMapping("/tokens/{id}")
    public McpTokenDto updateToken(@PathVariable long id,
                                   @Valid @RequestBody UpdateTokenRequest request) {
        var updated = tokenService.updateToken(
                tutorContext.tutorId(),
                id,
                request.name(),
                request.allowedTools(),
                request.revoked());
        return McpTokenDto.from(updated, null);
    }

    @DeleteMapping("/tokens/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteToken(@PathVariable long id) {
        tokenService.deleteToken(tutorContext.tutorId(), id);
    }

    @GetMapping("/tools")
    public ToolsResponse listTools() {
        return new ToolsResponse(catalog.catalog().stream().map(McpToolDto::from).toList());
    }

    public record TokensResponse(List<McpTokenDto> tokens) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record McpTokenDto(
            long id,
            String name,
            String tokenPrefix,
            List<String> allowedTools,
            boolean revoked,
            Instant createdAt,
            Instant lastUsedAt,
            String token) {

        static McpTokenDto from(McpTokenView view, String token) {
            return new McpTokenDto(
                    view.id(),
                    view.name(),
                    view.tokenPrefix(),
                    view.allowedTools(),
                    view.revoked(),
                    view.createdAt(),
                    view.lastUsedAt(),
                    token);
        }
    }

    public record CreateTokenRequest(
            @NotBlank(message = "Укажите название токена")
            @Size(max = 120, message = "Название не длиннее 120 символов")
            String name,
            @NotNull(message = "Выберите инструменты")
            List<@NotBlank(message = "Имя инструмента не может быть пустым") String> allowedTools) {
    }

    public record UpdateTokenRequest(
            @Size(max = 120, message = "Название не длиннее 120 символов")
            String name,
            List<@NotBlank(message = "Имя инструмента не может быть пустым") String> allowedTools,
            Boolean revoked) {
    }

    public record ToolsResponse(List<McpToolDto> tools) {
    }

    public record McpToolDto(String name, String title, String description, McpToolGroup group,
                             String toolName, String action) {
        static McpToolDto from(McpToolInfo info) {
            return new McpToolDto(info.name(), info.title(), info.description(), info.group(), info.toolName(), info.action());
        }
    }
}
