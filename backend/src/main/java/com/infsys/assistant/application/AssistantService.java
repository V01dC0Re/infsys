package com.infsys.assistant.application;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.infsys.common.application.ApiError;
import com.infsys.common.application.ApiErrors;
import com.infsys.mcp.application.McpArguments;
import com.infsys.mcp.application.McpToolCatalog;
import com.infsys.mcp.application.McpToolContext;
import com.infsys.mcp.application.McpToolDefinition;
import com.infsys.mcp.application.McpToolGroup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Встроенный чат-помощник репетитора поверх плоских инструментов
 * {@link McpToolCatalog}. Работает с любым OpenAI-совместимым API;
 * ключ и история хранятся только в браузере пользователя.
 */
@Service
public class AssistantService {
    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);
    private static final int MAX_TOOL_ROUNDS = 6;
    private static final int MAX_HISTORY_MESSAGES = 40;
    private static final int MAX_TOOL_RESULT_CHARS = 60_000;
    private static final int MAX_ERROR_DETAIL_CHARS = 240;
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);
    private static final DateTimeFormatter PROMPT_TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm (EEEE)", Locale.forLanguageTag("ru"));

    static final Set<String> READ_TOOLS = Set.of(
            "list_students",
            "get_student_curriculum",
            "list_lessons",
            "find_free_slots",
            "list_recurring_rules",
            "daily_preparation",
            "list_templates",
            "get_template",
            "list_materials",
            "get_student_share_link"
    );

    static final Set<String> SAFE_WRITE_TOOLS = Set.of(
            "create_lesson",
            "reschedule_lesson",
            "assign_lesson_topics",
            "create_recurring_rule",
            "create_recurring_rules_batch",
            "extend_recurring_rule",
            "create_student",
            "update_student",
            "create_student_course",
            "add_course_lesson",
            "update_course_lesson",
            "sync_course_order",
            "distribute_course",
            "update_preparation_checklist",
            "create_template",
            "add_template_lesson"
    );

    static final Set<String> DANGEROUS_TOOLS = Set.of(
            "cancel_lesson",
            "complete_lesson",
            "delete_recurring_rule",
            "generate_student_share_link",
            "revoke_student_share_link",
            "delete_student_course",
            "delete_template",
            "archive_template_lesson",
            "delete_course_lesson",
            "delete_material"
    );

    private static final Set<String> TOOLS_REQUIRING_CONFIRM_FLAG = Set.of(
            "generate_student_share_link",
            "revoke_student_share_link",
            "delete_student_course",
            "delete_template",
            "delete_course_lesson",
            "delete_material"
    );

    private static final Set<String> ALLOWED_TOOLS = buildAllowedTools();

    private final McpToolCatalog toolCatalog;
    private final ObjectMapper objectMapper;
    private final String defaultTimeZone;
    private final HttpClient httpClient;

    public AssistantService(McpToolCatalog toolCatalog,
                            ObjectMapper objectMapper,
                            @Value("${app.time-zone:Europe/Moscow}") String defaultTimeZone) {
        this.toolCatalog = toolCatalog;
        this.objectMapper = objectMapper;
        this.defaultTimeZone = defaultTimeZone;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public List<AssistantToolInfo> availableTools() {
        return toolCatalog.rawTools().stream()
                .filter(tool -> ALLOWED_TOOLS.contains(tool.name()))
                .map(tool -> new AssistantToolInfo(
                        tool.name(),
                        tool.title(),
                        tool.group(),
                        DANGEROUS_TOOLS.contains(tool.name())))
                .toList();
    }

    public ChatResponse chat(long tutorId, LlmConfig config, ChatRequest request) {
        var resolvedConfig = validateConfig(config);
        var zoneId = resolveZone(request.timezone());
        var toolsPayload = buildOpenAiTools();
        var context = new McpToolContext(tutorId, 0L, ALLOWED_TOOLS);

        var conversation = new ArrayList<Map<String, Object>>();
        var toolEvents = new ArrayList<ToolEvent>();
        boolean dataChanged = false;
        List<Map<String, Object>> queuedCalls = List.of();

        if (request.pendingDecision() != null) {
            var decision = request.pendingDecision();
            if (!decision.approved()) {
                return new ChatResponse(
                        "Хорошо, действие отменено.",
                        List.of(),
                        false,
                        null);
            }
            validateToolAllowed(decision.name());
            var prior = sanitizeContinuationMessages(decision.continuationMessages());
            if (prior.isEmpty()) {
                throw new AssistantException(400, "BAD_REQUEST",
                        "Не удалось восстановить контекст подтверждённого действия. Повторите запрос.");
            }
            conversation.addAll(prior);

            var argsCopy = new LinkedHashMap<String, Object>();
            if (decision.arguments() != null) {
                argsCopy.putAll(decision.arguments());
            }
            if (TOOLS_REQUIRING_CONFIRM_FLAG.contains(decision.name())) {
                argsCopy.put("confirm", true);
            }

            var execution = executeTool(context, decision.name(), argsCopy);
            toolEvents.add(execution.event());
            if (execution.dataChanged()) {
                dataChanged = true;
            }
            conversation.add(toolResultMessage(decision.toolCallId(), execution.content()));
            if (decision.remainingToolCalls() != null && !decision.remainingToolCalls().isEmpty()) {
                queuedCalls = decision.remainingToolCalls();
            }
        } else {
            var history = sanitizeHistory(request.messages());
            if (history.isEmpty()) {
                throw new AssistantException(400, "BAD_REQUEST", "Напишите сообщение помощнику.");
            }
            conversation.addAll(history);
        }

        if (!queuedCalls.isEmpty()) {
            var batch = processToolCalls(context, queuedCalls, conversation, toolEvents, dataChanged);
            dataChanged = batch.dataChanged();
            if (batch.pendingAction() != null) {
                return new ChatResponse("", toolEvents, dataChanged, batch.pendingAction());
            }
        }

        for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
            var payload = new LinkedHashMap<String, Object>();
            payload.put("model", resolvedConfig.model());
            payload.put("messages", prependSystemMessage(conversation, zoneId));
            if (!toolsPayload.isEmpty()) {
                payload.put("tools", toolsPayload);
                payload.put("tool_choice", "auto");
            }

            var responseBody = callCompletions(resolvedConfig, payload);
            var messageNode = extractAssistantMessage(responseBody);
            var toolCallsNode = messageNode.path("tool_calls");

            if (toolCallsNode.isArray() && !toolCallsNode.isEmpty()) {
                var assistantMessage = toAssistantToolCallMessage(messageNode, toolCallsNode);
                conversation.add(assistantMessage);

                var calls = parseToolCalls(toolCallsNode);
                var batch = processToolCalls(context, calls, conversation, toolEvents, dataChanged);
                dataChanged = batch.dataChanged();
                if (batch.pendingAction() != null) {
                    return new ChatResponse("", toolEvents, dataChanged, batch.pendingAction());
                }
                continue;
            }

            var reply = extractContentText(messageNode.get("content"));
            if (reply.isBlank()) {
                reply = dataChanged
                        ? "Готово, изменения сохранены."
                        : "Не удалось получить текстовый ответ от модели.";
            }
            return new ChatResponse(reply, toolEvents, dataChanged, null);
        }

        return new ChatResponse(
                "Я выполнил несколько шагов, но не успел завершить запрос. Попробуйте уточнить или продолжить.",
                toolEvents,
                dataChanged,
                null);
    }

    private BatchOutcome processToolCalls(McpToolContext context,
                                        List<Map<String, Object>> calls,
                                        List<Map<String, Object>> conversation,
                                        List<ToolEvent> toolEvents,
                                        boolean dataChanged) {
        for (int i = 0; i < calls.size(); i++) {
            var call = calls.get(i);
            var callId = asString(call.get("id"));
            var functionMap = asMap(call.get("function"));
            var toolName = asString(functionMap.get("name"));
            var argsMap = parseJsonArguments(functionMap.get("arguments"));

            if (DANGEROUS_TOOLS.contains(toolName) && ALLOWED_TOOLS.contains(toolName)) {
                var definition = toolCatalog.findRawTool(toolName).orElse(null);
                var title = definition != null ? definition.title() : toolName;
                var remaining = i + 1 < calls.size()
                        ? new ArrayList<>(calls.subList(i + 1, calls.size()))
                        : List.<Map<String, Object>>of();
                var pending = new PendingAction(
                        callId,
                        toolName,
                        title,
                        argsMap,
                        buildActionSummary(toolName, title, argsMap),
                        new ArrayList<>(conversation),
                        remaining);
                return new BatchOutcome(dataChanged, pending);
            }

            var execution = executeTool(context, toolName, argsMap);
            toolEvents.add(execution.event());
            if (execution.dataChanged()) {
                dataChanged = true;
            }
            conversation.add(toolResultMessage(callId, execution.content()));
        }
        return new BatchOutcome(dataChanged, null);
    }

    private ToolExecution executeTool(McpToolContext context, String toolName, Map<String, Object> args) {
        if (!ALLOWED_TOOLS.contains(toolName)) {
            var error = ApiError.of("TOOL_NOT_AVAILABLE", "Инструмент недоступен встроенному помощнику: " + toolName);
            return new ToolExecution(
                    new ToolEvent(toolName, toolName, false, McpToolGroup.READ),
                    toToolJson(Map.of("ok", false, "code", error.code(), "message", error.message())),
                    false);
        }
        var definition = toolCatalog.findRawTool(toolName).orElse(null);
        if (definition == null) {
            var error = ApiError.of("TOOL_NOT_FOUND", "Инструмент не найден: " + toolName);
            return new ToolExecution(
                    new ToolEvent(toolName, toolName, false, McpToolGroup.READ),
                    toToolJson(Map.of("ok", false, "code", error.code(), "message", error.message())),
                    false);
        }
        try {
            var result = definition.handler().handle(context, args);
            boolean wrote = !READ_TOOLS.contains(definition.name());
            var payload = new LinkedHashMap<String, Object>();
            payload.put("ok", true);
            payload.put("result", result);
            return new ToolExecution(
                    new ToolEvent(definition.name(), definition.title(), true, definition.group()),
                    toToolJson(payload),
                    wrote);
        } catch (McpArguments.McpArgumentException exception) {
            var error = exception.getError();
            return new ToolExecution(
                    new ToolEvent(definition.name(), definition.title(), false, definition.group()),
                    toToolJson(errorPayload(error)),
                    false);
        } catch (RuntimeException exception) {
            var translated = ApiErrors.translate(exception);
            if (translated != null) {
                return new ToolExecution(
                        new ToolEvent(definition.name(), definition.title(), false, definition.group()),
                        toToolJson(errorPayload(translated)),
                        false);
            }
            log.warn("Assistant tool {} failed unexpectedly", toolName, exception);
            return new ToolExecution(
                    new ToolEvent(definition.name(), definition.title(), false, definition.group()),
                    toToolJson(errorPayload(ApiError.of("INTERNAL_ERROR", "Не удалось выполнить действие."))),
                    false);
        }
    }

    private ResolvedConfig validateConfig(LlmConfig config) {
        if (config == null || config.baseUrl() == null || config.baseUrl().isBlank()) {
            throw new AssistantException(400, "BAD_REQUEST",
                    "Укажите Base URL провайдера в настройках помощника.");
        }
        if (config.model() == null || config.model().isBlank()) {
            throw new AssistantException(400, "BAD_REQUEST",
                    "Укажите название модели в настройках помощника.");
        }
        var url = resolveCompletionsUrl(config.baseUrl());
        var apiKey = config.apiKey() == null ? "" : config.apiKey().trim();
        return new ResolvedConfig(url, apiKey, config.model().trim());
    }

    static URI resolveCompletionsUrl(String rawBaseUrl) {
        var trimmed = rawBaseUrl.trim();
        URI parsed;
        try {
            parsed = URI.create(trimmed);
        } catch (IllegalArgumentException exception) {
            throw new AssistantException(400, "BAD_REQUEST",
                    "Некорректный Base URL провайдера. Пример: https://api.openai.com/v1");
        }
        var scheme = parsed.getScheme() == null ? "" : parsed.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new AssistantException(400, "BAD_REQUEST",
                    "Base URL должен начинаться с http:// или https://");
        }
        if (parsed.getHost() == null || parsed.getHost().isBlank()) {
            throw new AssistantException(400, "BAD_REQUEST",
                    "Укажите полный Base URL провайдера с адресом сервера.");
        }
        var path = parsed.getRawPath() == null ? "" : parsed.getRawPath();
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        if (!path.endsWith("/chat/completions")) {
            path = path + "/chat/completions";
        }
        var portPart = parsed.getPort() >= 0 ? ":" + parsed.getPort() : "";
        var normalized = scheme + "://" + parsed.getHost() + portPart + path;
        return URI.create(normalized);
    }

    private JsonNode callCompletions(ResolvedConfig config, Map<String, Object> payload) {
        byte[] bodyBytes;
        try {
            bodyBytes = objectMapper.writeValueAsBytes(payload);
        } catch (JsonProcessingException exception) {
            throw new AssistantException(400, "BAD_REQUEST", "Не удалось подготовить запрос к модели.");
        }

        var builder = HttpRequest.newBuilder(config.completionsUri())
                .timeout(REQUEST_TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(bodyBytes));
        if (!config.apiKey().isEmpty()) {
            builder.header("Authorization", "Bearer " + config.apiKey());
        }

        HttpResponse<byte[]> response;
        try {
            response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (HttpTimeoutException exception) {
            throw new AssistantException(502, "LLM_TIMEOUT",
                    "Провайдер ИИ не ответил вовремя. Попробуйте ещё раз.");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssistantException(502, "LLM_UNAVAILABLE",
                    "Запрос к провайдеру ИИ был прерван.");
        } catch (IOException exception) {
            throw new AssistantException(502, "LLM_UNAVAILABLE",
                    "Не удалось подключиться к провайдеру ИИ. Проверьте Base URL и доступность сервиса.");
        }

        int status = response.statusCode();
        var rawText = new String(response.body(), StandardCharsets.UTF_8);
        if (status < 200 || status >= 300) {
            var detail = extractProviderError(rawText);
            if (status == 401 || status == 403) {
                throw new AssistantException(502, "LLM_AUTH_ERROR",
                        "API-ключ отклонён провайдером (" + status + "). Проверьте ключ в настройках помощника.");
            }
            if (status == 404) {
                throw new AssistantException(502, "LLM_ENDPOINT_ERROR",
                        "Провайдер не нашёл endpoint или модель (404). Проверьте Base URL и название модели."
                                + formatDetail(detail));
            }
            if (status == 429) {
                throw new AssistantException(502, "LLM_RATE_LIMIT",
                        "Превышен лимит запросов провайдера (429). Попробуйте позже."
                                + formatDetail(detail));
            }
            throw new AssistantException(502, "LLM_ERROR",
                    "Ошибка провайдера ИИ (" + status + ")" + formatDetail(detail));
        }

        try {
            return objectMapper.readTree(rawText);
        } catch (JsonProcessingException exception) {
            throw new AssistantException(502, "LLM_ERROR",
                    "Провайдер ИИ вернул некорректный JSON-ответ.");
        }
    }

    private JsonNode extractAssistantMessage(JsonNode responseBody) {
        var choices = responseBody.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            throw new AssistantException(502, "LLM_ERROR",
                    "Провайдер ИИ вернул пустой список ответов.");
        }
        var message = choices.get(0).path("message");
        if (!message.isObject()) {
            throw new AssistantException(502, "LLM_ERROR",
                    "Провайдер ИИ вернул ответ без блока message.");
        }
        return message;
    }

    private List<Map<String, Object>> prependSystemMessage(List<Map<String, Object>> conversation, ZoneId zoneId) {
        var messages = new ArrayList<Map<String, Object>>(conversation.size() + 1);
        var system = new LinkedHashMap<String, Object>();
        system.put("role", "system");
        system.put("content", buildSystemPrompt(zoneId));
        messages.add(system);
        messages.addAll(conversation);
        return messages;
    }

    private String buildSystemPrompt(ZoneId zoneId) {
        var now = ZonedDateTime.now(zoneId);
        var formatted = now.format(PROMPT_TIME_FORMAT);
        var offset = now.getOffset().getId();
        return """
                Ты — встроенный помощник в органайзере репетитора. Отвечай кратко, дружелюбно и понятно на русском языке.
                Текущие дата и время пользователя: %s. Часовой пояс: %s (смещение %s).
                
                Правила работы с данными:
                - При упоминании имени ученика сначала вызови list_students, чтобы получить точный studentId.
                - Перед изменением или отменой занятия, сменой тем или чек-листа сначала вызови list_lessons или daily_preparation, чтобы получить актуальные lessonId и version.
                - Для работы с темами и курсами ученика используй get_student_curriculum.
                - Для создания/переноса занятий передавай даты в формате ISO-8601 со смещением (%s).
                - Перед потенциально опасным или необратимым действием (отмена/завершение занятия, удаление правила/курса/урока/шаблона/материала, выпуск/отзыв ссылки) НЕ проси пользователя писать «confirm» текстом — просто вызови нужный инструмент: интерфейс сам покажет карточку с кнопками «Подтвердить» и «Отмена».
                - Если инструмент вернул ошибку (ok=false), понятно объясни причину по-русски и предложи следующий шаг.
                - Не выводи сырой JSON, внутренние ID и служебные названия инструментов, если пользователь об этом не просит.
                """.formatted(formatted, zoneId.getId(), offset, offset);
    }

    private List<Map<String, Object>> buildOpenAiTools() {
        var result = new ArrayList<Map<String, Object>>();
        for (var tool : toolCatalog.rawTools()) {
            if (!ALLOWED_TOOLS.contains(tool.name())) {
                continue;
            }
            var function = new LinkedHashMap<String, Object>();
            function.put("name", tool.name());
            function.put("description", tool.title() + ". " + tool.description());
            function.put("parameters", sanitizeSchema(tool.inputSchema()));
            var entry = new LinkedHashMap<String, Object>();
            entry.put("type", "function");
            entry.put("function", function);
            result.add(entry);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private Object sanitizeSchema(Object node) {
        if (node instanceof Map<?, ?> map) {
            var copy = new LinkedHashMap<String, Object>();
            for (var entry : map.entrySet()) {
                var key = String.valueOf(entry.getKey());
                var value = entry.getValue();
                if ("const".equals(key)) {
                    copy.put("enum", List.of(value));
                } else {
                    copy.put(key, sanitizeSchema(value));
                }
            }
            return copy;
        }
        if (node instanceof List<?> list) {
            var copy = new ArrayList<>(list.size());
            for (var item : list) {
                copy.add(sanitizeSchema(item));
            }
            return copy;
        }
        return node;
    }

    private List<Map<String, Object>> sanitizeHistory(List<ChatMessage> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        var filtered = raw.stream()
                .filter(msg -> msg != null && msg.content() != null && !msg.content().isBlank())
                .filter(msg -> "user".equals(msg.role()) || "assistant".equals(msg.role()))
                .toList();
        int start = Math.max(0, filtered.size() - MAX_HISTORY_MESSAGES);
        var result = new ArrayList<Map<String, Object>>();
        for (int i = start; i < filtered.size(); i++) {
            var msg = filtered.get(i);
            var item = new LinkedHashMap<String, Object>();
            item.put("role", msg.role());
            item.put("content", msg.content());
            result.add(item);
        }
        return result;
    }

    private List<Map<String, Object>> sanitizeContinuationMessages(List<Map<String, Object>> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        var result = new ArrayList<Map<String, Object>>();
        for (var message : raw) {
            if (message == null) {
                continue;
            }
            var role = asString(message.get("role"));
            if ("user".equals(role) || "assistant".equals(role) || "tool".equals(role)) {
                result.add(new LinkedHashMap<>(message));
            }
        }
        return result;
    }

    private Map<String, Object> toAssistantToolCallMessage(JsonNode messageNode, JsonNode toolCallsNode) {
        var message = new LinkedHashMap<String, Object>();
        message.put("role", "assistant");
        var content = messageNode.get("content");
        message.put("content", content == null || content.isNull() ? null : extractContentText(content));
        message.put("tool_calls", objectMapper.convertValue(toolCallsNode, new TypeReference<List<Map<String, Object>>>() {
        }));
        return message;
    }

    private List<Map<String, Object>> parseToolCalls(JsonNode toolCallsNode) {
        return objectMapper.convertValue(toolCallsNode, new TypeReference<List<Map<String, Object>>>() {
        });
    }

    private Map<String, Object> parseJsonArguments(Object rawArgs) {
        if (rawArgs == null) {
            return new LinkedHashMap<>();
        }
        if (rawArgs instanceof Map<?, ?> map) {
            var copy = new LinkedHashMap<String, Object>();
            for (var entry : map.entrySet()) {
                copy.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            return copy;
        }
        var text = String.valueOf(rawArgs).trim();
        if (text.isEmpty()) {
            return new LinkedHashMap<>();
        }
        try {
            return objectMapper.readValue(text, new TypeReference<LinkedHashMap<String, Object>>() {
            });
        } catch (JsonProcessingException exception) {
            return new LinkedHashMap<>();
        }
    }

    private Map<String, Object> toolResultMessage(String toolCallId, String jsonContent) {
        var msg = new LinkedHashMap<String, Object>();
        msg.put("role", "tool");
        msg.put("tool_call_id", toolCallId);
        msg.put("content", jsonContent);
        return msg;
    }

    private String toToolJson(Object value) {
        try {
            var json = objectMapper.writeValueAsString(value);
            if (json.length() > MAX_TOOL_RESULT_CHARS) {
                return json.substring(0, MAX_TOOL_RESULT_CHARS) + "…(обрезано)";
            }
            return json;
        } catch (JsonProcessingException exception) {
            return "{\"ok\":false,\"code\":\"SERIALIZATION_ERROR\",\"message\":\"Не удалось сериализовать ответ\"}";
        }
    }

    private Map<String, Object> errorPayload(ApiError error) {
        var payload = new LinkedHashMap<String, Object>();
        payload.put("ok", false);
        payload.put("code", error.code());
        payload.put("message", error.message());
        payload.put("fieldErrors", error.fieldErrors());
        return payload;
    }

    private String extractContentText(JsonNode contentNode) {
        if (contentNode == null || contentNode.isNull()) {
            return "";
        }
        if (contentNode.isTextual()) {
            return contentNode.asText().trim();
        }
        if (contentNode.isArray()) {
            var parts = new ArrayList<String>();
            for (var part : contentNode) {
                if (part.isObject() && part.hasNonNull("text")) {
                    parts.add(part.get("text").asText());
                } else if (part.isTextual()) {
                    parts.add(part.asText());
                }
            }
            return String.join("\n", parts).trim();
        }
        return contentNode.toString().trim();
    }

    private String extractProviderError(String rawBody) {
        if (rawBody == null || rawBody.isBlank()) {
            return "";
        }
        try {
            var node = objectMapper.readTree(rawBody);
            var message = node.path("error").path("message");
            if (message.isTextual() && !message.asText().isBlank()) {
                return truncate(message.asText().trim(), MAX_ERROR_DETAIL_CHARS);
            }
            var fallback = node.path("message");
            if (fallback.isTextual() && !fallback.asText().isBlank()) {
                return truncate(fallback.asText().trim(), MAX_ERROR_DETAIL_CHARS);
            }
        } catch (JsonProcessingException ignored) {
            // ответ не JSON
        }
        return "";
    }

    private static String formatDetail(String detail) {
        return detail.isEmpty() ? "" : ": " + detail;
    }

    private static String truncate(String value, int maxLen) {
        return value.length() <= maxLen ? value : value.substring(0, maxLen) + "…";
    }

    private ZoneId resolveZone(String requested) {
        if (requested != null && !requested.isBlank()) {
            try {
                return ZoneId.of(requested.trim());
            } catch (Exception ignored) {
                // fallback to default time zone
            }
        }
        return ZoneId.of(defaultTimeZone);
    }

    private static void validateToolAllowed(String name) {
        if (name == null || !ALLOWED_TOOLS.contains(name)) {
            throw new AssistantException(400, "BAD_REQUEST",
                    "Действие не разрешено для встроенного помощника.");
        }
    }

    private static String buildActionSummary(String name, String title, Map<String, Object> args) {
        if (args == null || args.isEmpty()) {
            return title;
        }
        var details = args.entrySet().stream()
                .filter(entry -> !"confirm".equals(entry.getKey()))
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(Collectors.joining(", "));
        return details.isEmpty() ? title : title + " (" + details + ")";
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        if (value instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }

    private static String asString(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static Set<String> buildAllowedTools() {
        var set = new LinkedHashSet<String>();
        set.addAll(READ_TOOLS);
        set.addAll(SAFE_WRITE_TOOLS);
        set.addAll(DANGEROUS_TOOLS);
        return Set.copyOf(set);
    }

    public record LlmConfig(String baseUrl, String apiKey, String model) {
    }

    public record ChatRequest(
            List<ChatMessage> messages,
            String timezone,
            PendingDecision pendingDecision) {
    }

    public record ChatMessage(String role, String content) {
    }

    public record PendingDecision(
            String toolCallId,
            String name,
            Map<String, Object> arguments,
            boolean approved,
            List<Map<String, Object>> continuationMessages,
            List<Map<String, Object>> remainingToolCalls) {
    }

    public record ChatResponse(
            String reply,
            List<ToolEvent> toolEvents,
            boolean dataChanged,
            PendingAction pendingAction) {
    }

    public record ToolEvent(String name, String title, boolean ok, McpToolGroup group) {
    }

    public record PendingAction(
            String toolCallId,
            String name,
            String title,
            Map<String, Object> arguments,
            String summary,
            List<Map<String, Object>> continuationMessages,
            List<Map<String, Object>> remainingToolCalls) {
    }

    public record AssistantToolInfo(String name, String title, McpToolGroup group, boolean requiresConfirmation) {
    }

    private record ResolvedConfig(URI completionsUri, String apiKey, String model) {
    }

    private record ToolExecution(ToolEvent event, String content, boolean dataChanged) {
    }

    private record BatchOutcome(boolean dataChanged, PendingAction pendingAction) {
    }
}
