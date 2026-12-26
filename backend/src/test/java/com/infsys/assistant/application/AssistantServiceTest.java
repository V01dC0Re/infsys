package com.infsys.assistant.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.infsys.assistant.application.AssistantService.ChatMessage;
import com.infsys.assistant.application.AssistantService.ChatRequest;
import com.infsys.assistant.application.AssistantService.LlmConfig;
import com.infsys.assistant.application.AssistantService.PendingDecision;
import com.infsys.curriculum.application.CourseTemplateService;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.materials.application.MaterialService;
import com.infsys.mcp.application.McpToolCatalog;
import com.infsys.preparation.application.PreparationService;
import com.infsys.schedule.application.LessonApplicationService;
import com.infsys.schedule.application.LessonView;
import com.infsys.schedule.application.RecurringRuleService;
import com.infsys.schedule.application.SlotFinderService;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.students.application.StudentService;
import com.infsys.students.application.StudentSummary;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AssistantServiceTest {
    private HttpServer server;
    private String baseUrl;
    private Queue<StubResponse> responses;
    private List<CapturedRequest> requests;

    private StudentService studentService;
    private LessonApplicationService lessonService;
    private AssistantService assistantService;

    @BeforeEach
    void setUp() throws IOException {
        responses = new ConcurrentLinkedQueue<>();
        requests = new CopyOnWriteArrayList<>();

        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handleExchange);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";

        studentService = mock(StudentService.class);
        lessonService = mock(LessonApplicationService.class);
        var objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
        var validator = Validation.buildDefaultValidatorFactory().getValidator();
        var catalog = new McpToolCatalog(
                studentService,
                mock(StudentCourseService.class),
                lessonService,
                mock(SlotFinderService.class),
                mock(RecurringRuleService.class),
                mock(PreparationService.class),
                mock(CourseTemplateService.class),
                mock(MaterialService.class),
                objectMapper,
                validator);
        assistantService = new AssistantService(catalog, objectMapper, "Europe/Moscow");
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void everyCuratedToolExistsInRawCatalog() {
        var tools = assistantService.availableTools();
        var expectedCount = AssistantService.READ_TOOLS.size()
                + AssistantService.SAFE_WRITE_TOOLS.size()
                + AssistantService.DANGEROUS_TOOLS.size();
        assertThat(tools).hasSize(expectedCount);
        assertThat(tools.stream().filter(AssistantService.AssistantToolInfo::requiresConfirmation)
                .map(AssistantService.AssistantToolInfo::name))
                .containsExactlyInAnyOrderElementsOf(AssistantService.DANGEROUS_TOOLS);
    }

    @Test
    void normalizesCompletionsUrlAndRejectsUnsafeSchemes() {
        assertThat(AssistantService.resolveCompletionsUrl("https://api.openai.com/v1").toString())
                .isEqualTo("https://api.openai.com/v1/chat/completions");
        assertThat(AssistantService.resolveCompletionsUrl("https://api.openai.com/v1/").toString())
                .isEqualTo("https://api.openai.com/v1/chat/completions");
        assertThat(AssistantService.resolveCompletionsUrl("https://openrouter.ai/api/v1/chat/completions").toString())
                .isEqualTo("https://openrouter.ai/api/v1/chat/completions");
        assertThat(AssistantService.resolveCompletionsUrl("http://localhost:11434/v1").toString())
                .isEqualTo("http://localhost:11434/v1/chat/completions");

        assertThatThrownBy(() -> AssistantService.resolveCompletionsUrl("file:///etc/passwd"))
                .isInstanceOf(AssistantException.class)
                .extracting("statusCode", "code")
                .containsExactly(400, "BAD_REQUEST");
    }

    @Test
    void executesSafeReadAndWriteToolLoopAndOmitsBlankApiKey() {
        when(studentService.listForTutor(10L)).thenReturn(List.of(
                new StudentSummary(7L, "Анна", "Петрова", "", null)));
        when(lessonService.createLesson(
                10L, 7L,
                Instant.parse("2026-12-27T09:00:00Z"),
                Instant.parse("2026-12-27T10:00:00Z")))
                .thenReturn(new LessonView(
                        42L, 7L, "Анна Петрова",
                        Instant.parse("2026-12-27T09:00:00Z"),
                        Instant.parse("2026-12-27T10:00:00Z"),
                        LessonStatus.SCHEDULED, 1, null, null, List.of()));

        responses.add(new StubResponse(200, """
                {
                  "choices": [{
                    "message": {
                      "role": "assistant",
                      "content": null,
                      "tool_calls": [{
                        "id": "call_1",
                        "type": "function",
                        "function": {"name": "list_students", "arguments": "{}"}
                      }]
                    }
                  }]
                }
                """));
        responses.add(new StubResponse(200, """
                {
                  "choices": [{
                    "message": {
                      "role": "assistant",
                      "content": null,
                      "tool_calls": [{
                        "id": "call_2",
                        "type": "function",
                        "function": {
                          "name": "create_lesson",
                          "arguments": "{\\"studentId\\":7,\\"startAt\\":\\"2026-12-27T12:00:00+03:00\\",\\"endAt\\":\\"2026-12-27T13:00:00+03:00\\"}"
                        }
                      }]
                    }
                  }]
                }
                """));
        responses.add(new StubResponse(200, """
                {
                  "choices": [{
                    "message": {
                      "role": "assistant",
                      "content": "Готово, добавил занятие для Анны Петровой."
                    }
                  }]
                }
                """));

        var response = assistantService.chat(
                10L,
                new LlmConfig(baseUrl, "   ", "llama3.2"),
                new ChatRequest(List.of(new ChatMessage("user", "Поставь Анне урок")), "Europe/Moscow", null));

        assertThat(response.reply()).isEqualTo("Готово, добавил занятие для Анны Петровой.");
        assertThat(response.dataChanged()).isTrue();
        assertThat(response.pendingAction()).isNull();
        assertThat(response.toolEvents()).hasSize(2);
        assertThat(response.toolEvents().get(0).name()).isEqualTo("list_students");
        assertThat(response.toolEvents().get(1).name()).isEqualTo("create_lesson");

        assertThat(requests).hasSize(3);
        assertThat(requests.get(0).path()).isEqualTo("/v1/chat/completions");
        assertThat(requests.get(0).authHeader()).isNull();
        assertThat(requests.get(0).body()).doesNotContain("\"oneOf\"");
        assertThat(requests.get(0).body()).doesNotContain("\"const\"");
    }

    @Test
    void pausesOnDangerousToolAndResumesOnApprovalOrCancels() {
        when(lessonService.cancelLesson(10L, 42L, 3)).thenReturn(new LessonView(
                42L, 7L, "Анна Петрова",
                Instant.parse("2026-12-27T09:00:00Z"),
                Instant.parse("2026-12-27T10:00:00Z"),
                LessonStatus.CANCELLED, 4, null, null, List.of()));

        responses.add(new StubResponse(200, """
                {
                  "choices": [{
                    "message": {
                      "role": "assistant",
                      "content": null,
                      "tool_calls": [{
                        "id": "call_danger",
                        "type": "function",
                        "function": {"name": "cancel_lesson", "arguments": "{\\"lessonId\\":42,\\"version\\":3}"}
                      }]
                    }
                  }]
                }
                """));

        var paused = assistantService.chat(
                10L,
                new LlmConfig(baseUrl, "sk-test", "gpt-4o-mini"),
                new ChatRequest(List.of(new ChatMessage("user", "Отмени урок 42")), "Europe/Moscow", null));

        assertThat(paused.pendingAction()).isNotNull();
        assertThat(paused.pendingAction().name()).isEqualTo("cancel_lesson");
        assertThat(paused.dataChanged()).isFalse();
        verify(lessonService, never()).cancelLesson(10L, 42L, 3);
        assertThat(requests.get(0).authHeader()).isEqualTo("Bearer sk-test");

        var pending = paused.pendingAction();
        var cancelled = assistantService.chat(
                10L,
                new LlmConfig(baseUrl, "sk-test", "gpt-4o-mini"),
                new ChatRequest(List.of(), "Europe/Moscow", new PendingDecision(
                        pending.toolCallId(), pending.name(), pending.arguments(), false,
                        pending.continuationMessages(), pending.remainingToolCalls())));
        assertThat(cancelled.reply()).isEqualTo("Хорошо, действие отменено.");
        assertThat(cancelled.dataChanged()).isFalse();
        verify(lessonService, never()).cancelLesson(10L, 42L, 3);

        responses.add(new StubResponse(200, """
                {
                  "choices": [{
                    "message": {
                      "role": "assistant",
                      "content": "Занятие отменено."
                    }
                  }]
                }
                """));

        var approved = assistantService.chat(
                10L,
                new LlmConfig(baseUrl, "sk-test", "gpt-4o-mini"),
                new ChatRequest(List.of(), "Europe/Moscow", new PendingDecision(
                        pending.toolCallId(), pending.name(), pending.arguments(), true,
                        pending.continuationMessages(), pending.remainingToolCalls())));
        assertThat(approved.reply()).isEqualTo("Занятие отменено.");
        assertThat(approved.dataChanged()).isTrue();
        assertThat(approved.toolEvents()).hasSize(1);
        assertThat(approved.toolEvents().get(0).name()).isEqualTo("cancel_lesson");
        verify(lessonService).cancelLesson(10L, 42L, 3);
    }

    @Test
    void mapsUpstream401To502SoClientDoesNotLogOutTutor() {
        responses.add(new StubResponse(401, """
                {"error":{"message":"Incorrect API key provided"}}
                """));

        assertThatThrownBy(() -> assistantService.chat(
                10L,
                new LlmConfig(baseUrl, "bad-key", "gpt-4o-mini"),
                new ChatRequest(List.of(new ChatMessage("user", "Привет")), "Europe/Moscow", null)))
                .isInstanceOf(AssistantException.class)
                .satisfies(ex -> {
                    var assistantException = (AssistantException) ex;
                    assertThat(assistantException.getStatusCode()).isEqualTo(502);
                    assertThat(assistantException.getCode()).isEqualTo("LLM_AUTH_ERROR");
                    assertThat(assistantException.getMessage()).contains("401");
                    assertThat(assistantException.getMessage()).doesNotContain("bad-key");
                });
    }

    @Test
    void processesRemainingToolCallAfterApproval() {
        when(studentService.listForTutor(10L)).thenReturn(List.of());
        when(lessonService.cancelLesson(10L, 42L, 3)).thenReturn(new LessonView(
                42L, 7L, "Анна Петрова",
                Instant.parse("2026-12-27T09:00:00Z"),
                Instant.parse("2026-12-27T10:00:00Z"),
                LessonStatus.CANCELLED, 4, null, null, List.of()));

        responses.add(new StubResponse(200, """
                {
                  "choices": [{
                    "message": {
                      "role": "assistant",
                      "content": null,
                      "tool_calls": [
                        {
                          "id": "call_1",
                          "type": "function",
                          "function": {"name": "cancel_lesson", "arguments": "{\\"lessonId\\":42,\\"version\\":3}"}
                        },
                        {
                          "id": "call_2",
                          "type": "function",
                          "function": {"name": "list_students", "arguments": "{}"}
                        }
                      ]
                    }
                  }]
                }
                """));
        var paused = assistantService.chat(
                10L,
                new LlmConfig(baseUrl, "sk-test", "gpt-4o-mini"),
                new ChatRequest(List.of(new ChatMessage("user", "Отмени и проверь")), "Europe/Moscow", null));
        assertThat(paused.pendingAction().remainingToolCalls()).hasSize(1);

        responses.add(new StubResponse(200, """
                {
                  "choices": [{
                    "message": {
                      "role": "assistant",
                      "content": "Отменил и проверил список."
                    }
                  }]
                }
                """));
        var resumed = assistantService.chat(
                10L,
                new LlmConfig(baseUrl, "sk-test", "gpt-4o-mini"),
                new ChatRequest(List.of(), "Europe/Moscow", new PendingDecision(
                        paused.pendingAction().toolCallId(),
                        paused.pendingAction().name(),
                        paused.pendingAction().arguments(),
                        true,
                        paused.pendingAction().continuationMessages(),
                        paused.pendingAction().remainingToolCalls())));

        assertThat(resumed.reply()).isEqualTo("Отменил и проверил список.");
        assertThat(resumed.toolEvents()).extracting(AssistantService.ToolEvent::name)
                .containsExactly("cancel_lesson", "list_students");
        assertThat(resumed.dataChanged()).isTrue();
    }

    private void handleExchange(HttpExchange exchange) throws IOException {
        var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        var auth = exchange.getRequestHeaders().getFirst("Authorization");
        requests.add(new CapturedRequest(exchange.getRequestURI().getPath(), auth, body));

        var stub = responses.poll();
        int status = stub != null ? stub.status() : 500;
        var payload = (stub != null ? stub.body() : "{\"error\":{\"message\":\"No stub response\"}}")
                .getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, payload.length);
        try (var out = exchange.getResponseBody()) {
            out.write(payload);
        }
    }

    private record StubResponse(int status, String body) {
    }

    private record CapturedRequest(String path, String authHeader, String body) {
    }
}
