package com.infsys.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.identity.application.JwtService;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.mcp.application.McpToolCatalog;
import com.infsys.mcp.application.McpToolDefinition.McpToolInfo;
import com.infsys.mcp.application.McpToolGroup;
import com.infsys.students.persistence.StudentProfile;
import com.infsys.students.persistence.StudentProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Сквозная проверка MCP-эндпоинта на живом Tomcat: bearer-авторизация,
 * выдача только разрешённых токеном инструментов, вызовы чтения/записи
 * через application-сервисы и отзыв токена.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=${PERSISTENCE_TEST_DB_URL}",
        "spring.datasource.username=${PERSISTENCE_TEST_DB_USERNAME:infsys}",
        "spring.datasource.password=${PERSISTENCE_TEST_DB_PASSWORD:infsys}"
})
@EnabledIfEnvironmentVariable(named = "PERSISTENCE_TEST_DB_URL", matches = "jdbc:postgresql:.+")
class McpIntegrationTest {
    private static final String TUTOR_EMAIL = "mcp-it@example.test";

    @Autowired private UserAccountRepository accounts;
    @Autowired private StudentProfileRepository students;
    @Autowired private TestRestTemplate restTemplate;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private StudentCourseService courseService;
    @Autowired private McpToolCatalog catalog;
    @LocalServerPort private int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private long tutorId;
    private long studentId;
    private String tutorAccessToken;

    @BeforeEach
    void seedTutorAndStudent() {
        tutorId = accounts.findByEmail(TUTOR_EMAIL)
                .orElseGet(() -> accounts.save(new UserAccount(TUTOR_EMAIL, "hash")))
                .getId();
        tutorAccessToken = jwtService.createAccessToken(tutorId, TUTOR_EMAIL);
        studentId = students.save(new StudentProfile(tutorId, "Ученик-" + UUID.randomUUID())).getId();
    }

    @Test
    void readOnlyTokenListsAndCallsOnlyAllowedTools() throws Exception {
        var token = createToken("Только чтение", List.of("list_students"));

        assertThat(postMcp(null, null, """
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{
                  "protocolVersion":"2025-06-18","capabilities":{},
                  "clientInfo":{"name":"integration-test","version":"1.0"}
                }}
                """).statusCode()).isEqualTo(401);

        var session = initialize(token, "2025-06-18");
        assertThat(session.statusCode()).isEqualTo(200);
        assertThat(session.headers().firstValue("Mcp-Session-Id")).isPresent();
        var sessionId = session.headers().firstValue("Mcp-Session-Id").orElseThrow();

        var names = listTools(token, sessionId);
        assertThat(names).containsExactly("list_students");

        var studentsResult = callTool(token, sessionId, "list_students", Map.of());
        assertThat(studentsResult.path("isError").asBoolean()).isFalse();
        var payload = objectMapper.readTree(studentsResult.path("content").get(0).path("text").asText());
        assertThat(payload.path("students").toString()).contains("Ученик-");

        var disabledResult = callTool(token, sessionId, "create_lesson", Map.of(
                "studentId", studentId,
                "startAt", "2036-01-10T10:00:00+03:00",
                "endAt", "2036-01-10T11:00:00+03:00"));
        assertThat(disabledResult.path("isError").asBoolean()).isTrue();
        assertThat(disabledResult.path("content").get(0).path("text").asText())
                .contains("TOOL_NOT_ENABLED");
    }

    @Test
    void writeToolsUseApplicationServicesAndVersionChecks() throws Exception {
        var token = createToken("Запись", List.of(
                "list_lessons", "create_lesson", "cancel_lesson"));
        var sessionId = initialize(token, "2025-06-18").headers()
                .firstValue("Mcp-Session-Id").orElseThrow();

        // Далеко в будущем и в случайный день, чтобы не пересечься с данными других тестов.
        var dayOffset = 2000L + Math.floorMod(UUID.randomUUID().hashCode(), 5000);
        var start = OffsetDateTime.ofInstant(
                Instant.now().truncatedTo(ChronoUnit.HOURS).plus(dayOffset, ChronoUnit.DAYS),
                ZoneOffset.UTC);
        var end = start.plusHours(1);

        var created = callTool(token, sessionId, "create_lesson", Map.of(
                "studentId", studentId,
                "startAt", start.toString(),
                "endAt", end.toString()));
        assertThat(created.path("isError").asBoolean()).isFalse();
        var lesson = objectMapper.readTree(created.path("content").get(0).path("text").asText());
        var lessonId = lesson.path("id").asLong();
        var version = lesson.path("version").asInt();
        assertThat(lessonId).isPositive();

        // Отмена с устаревшей версией даёт доменный код VERSION_CONFLICT.
        var stale = callToolAction(token, sessionId, "change_lesson", "cancel", Map.of(
                "lessonId", lessonId,
                "version", version + 5));
        assertThat(stale.path("isError").asBoolean()).isTrue();
        assertThat(stale.path("content").get(0).path("text").asText()).contains("VERSION_CONFLICT");

        var cancelled = callToolAction(token, sessionId, "change_lesson", "cancel", Map.of(
                "lessonId", lessonId,
                "version", version));
        assertThat(cancelled.path("isError").asBoolean()).isFalse();
        var cancelledLesson = objectMapper.readTree(cancelled.path("content").get(0).path("text").asText());
        assertThat(cancelledLesson.path("status").asText()).isEqualTo("CANCELLED");
    }

    @Test
    void groupedToolsUseOldGrantsWithoutWideningThem() throws Exception {
        var fullToken = createToken("Все разрешения", catalog.permissionNames());
        var fullSession = initialize(fullToken, null).headers().firstValue("Mcp-Session-Id").orElseThrow();
        assertThat(listTools(fullToken, fullSession)).hasSize(30).doesNotHaveDuplicates()
                .doesNotContain("attach_course_lesson_material");
        var token = createToken("Только прикрепление к уроку курса", List.of("attach_course_lesson_material"));
        var session = initialize(token, null).headers().firstValue("Mcp-Session-Id").orElseThrow();
        assertThat(listTools(token, session)).containsExactly("attach_material");
        var denied = callPayloadAction(token, session, "attach_material", "template",
                Map.of("templateId", 1, "materialId", 1));
        assertThat(denied.path("code").asText()).isEqualTo("TOOL_NOT_ENABLED");
        var allowed = callPayloadAction(token, session, "attach_material", "course_lesson",
                Map.of("courseId", Long.MAX_VALUE, "lessonId", 1, "materialId", 1));
        assertThat(allowed.path("code").asText()).isEqualTo("NOT_FOUND");
    }

    @Test
    void readAndWriteGroupsDoNotGrantSensitiveOrDestructiveActions() throws Exception {
        var safeGrants = catalog.catalog().stream()
                .filter(info -> info.group() != McpToolGroup.DANGEROUS)
                .map(McpToolInfo::name)
                .toList();
        var token = createToken("Чтение и запись", safeGrants);
        var session = initialize(token, null).headers().firstValue("Mcp-Session-Id").orElseThrow();

        assertThat(listTools(token, session)).contains("edit_templates", "create_lesson")
                .doesNotContain("delete_material", "get_student_share_link", "change_student_share_link");
        var denied = callPayloadAction(token, session, "edit_templates", "delete",
                Map.of("templateId", 1, "confirm", true));
        assertThat(denied.path("code").asText()).isEqualTo("TOOL_NOT_ENABLED");
    }

    @Test
    void newCalendarToolsRespectTokenScopesAndUpdateOwnedSchedule() throws Exception {
        var tools = List.of("list_recurring_rules", "create_recurring_rule", "delete_recurring_rule",
                "assign_lesson_topics", "list_lessons", "find_free_slots");
        var readToken = createToken("Правила: чтение", List.of("list_recurring_rules"));
        var readSession = initialize(readToken, null).headers().firstValue("Mcp-Session-Id").orElseThrow();
        assertThat(listTools(readToken, readSession)).containsExactly("list_recurring_rules");
        var day = LocalDate.now(ZoneOffset.UTC).plusDays(3);
        var ruleArgs = Map.<String, Object>of(
                "studentId", studentId, "recurrenceType", "INTERVAL_DAYS", "localTime", "13:00",
                "timezone", "UTC", "durationMinutes", 60, "startsOn", day.toString(), "endsOn", day.toString());
        assertThat(callPayloadAction(readToken, readSession, "create_recurring_rules", "single", ruleArgs).path("code").asText())
                .isEqualTo("TOOL_NOT_ENABLED");

        var token = createToken("Календарь", tools);
        var session = initialize(token, null).headers().firstValue("Mcp-Session-Id").orElseThrow();
        assertThat(listTools(token, session)).containsExactlyInAnyOrder("list_recurring_rules", "create_recurring_rules",
                "edit_recurring_rule", "assign_lesson_topics", "list_lessons", "find_free_slots");

        var rule = callPayloadAction(token, session, "create_recurring_rules", "single", ruleArgs);
        assertThat(rule.path("generatedCount").asInt()).isEqualTo(1);
        long ruleId = rule.path("rule").path("id").asLong();
        assertThat(callPayload(readToken, readSession, "list_recurring_rules", Map.of("studentId", studentId))
                .path("rules").get(0).path("id").asLong()).isEqualTo(ruleId);

        var from = day.atStartOfDay().atOffset(ZoneOffset.UTC).toString();
        var to = day.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC).toString();
        var calendar = callPayload(token, session, "list_lessons", Map.of("from", from, "to", to));
        JsonNode lesson = null;
        for (var item : calendar.path("lessons")) {
            if (item.path("recurringRuleId").asLong() == ruleId) {
                lesson = item;
                break;
            }
        }
        assertThat(lesson).isNotNull();
        var course = courseService.createCourse(tutorId, studentId, null, "Новый курс");
        var withLesson = courseService.addOwnLesson(tutorId, course.id(), "Новая тема", null);
        var topics = List.of(withLesson.lessons().get(0).id());
        long lessonId = lesson.path("id").asLong();
        int version = lesson.path("version").asInt();
        assertThat(callPayload(token, session, "assign_lesson_topics", Map.of(
                "lessonId", lessonId, "version", version + 1, "lessonIds", topics)).path("code").asText())
                .isEqualTo("VERSION_CONFLICT");
        assertThat(callPayload(token, session, "assign_lesson_topics", Map.of(
                "lessonId", lessonId, "version", version, "lessonIds", topics))
                .path("topics").get(0).path("title").asText()).isEqualTo("Новая тема");
        assertThat(callPayload(token, session, "find_free_slots", Map.of(
                "from", from, "to", to, "durationMinutes", 60, "bufferMinutes", 25))
                .path("bufferMinutes").asInt()).isEqualTo(25);
        assertThat(callPayloadAction(token, session, "edit_recurring_rule", "delete", Map.of("ruleId", ruleId, "cancelFuture", true))
                .path("deleted").asBoolean()).isTrue();
        assertThat(callPayload(readToken, readSession, "list_recurring_rules", Map.of("studentId", studentId))
                .path("rules").size()).isZero();
        var allLessons = callPayload(token, session, "list_lessons", Map.of(
                "from", from, "to", to, "includeCancelled", true)).path("lessons");
        assertThat(allLessons).anySatisfy(item -> {
            assertThat(item.path("id").asLong()).isEqualTo(lessonId);
            assertThat(item.path("status").asText()).isEqualTo("CANCELLED");
        });
    }

    @Test
    void editsCourseAndTemplateTransfersFileAndRotatesStudentLink() throws Exception {
        var token = createToken("Курсы и материалы", List.of("create_template", "add_template_lesson",
                "create_student_course", "update_course_lesson", "upload_material", "download_material",
                "attach_course_lesson_material", "delete_material", "get_student_share_link",
                "generate_student_share_link", "revoke_student_share_link", "delete_student_course", "delete_template"));
        var session = initialize(token, null).headers().firstValue("Mcp-Session-Id").orElseThrow();
        var template = callPayloadAction(token, session, "edit_templates", "create", Map.of("title", "Шаблон " + UUID.randomUUID()));
        long templateId = template.path("id").asLong();
        assertThat(templateId).isPositive();
        callPayloadAction(token, session, "edit_template_lessons", "add", Map.of("templateId", templateId, "title", "Тема шаблона"));
        var course = callPayloadAction(token, session, "edit_student_courses", "create", Map.of("studentId", studentId, "templateId", templateId));
        long courseId = course.path("id").asLong();
        long topicId = course.path("lessons").get(0).path("id").asLong();
        var updated = callPayloadAction(token, session, "edit_course_lessons", "update", Map.of(
                "courseId", courseId, "lessonId", topicId, "title", "Свой заголовок"));
        assertThat(updated.path("lessons").get(0).path("title").asText()).isEqualTo("Свой заголовок");

        var upload = callPayload(token, session, "upload_material", Map.of(
                "filename", "test.txt", "mimeType", "text/plain", "contentBase64", "SGVsbG8="));
        long materialId = upload.path("id").asLong();
        assertThat(materialId).isPositive();
        try {
            var downloaded = callPayload(token, session, "download_material", Map.of("materialId", materialId));
            assertThat(downloaded.path("contentBase64").asText()).isEqualTo("SGVsbG8=");
            callPayloadAction(token, session, "attach_material", "course_lesson", Map.of(
                    "courseId", courseId, "lessonId", topicId, "materialId", materialId));

            var otherTutor = accounts.save(new UserAccount(UUID.randomUUID() + "@example.test", "hash"));
            var otherStudent = students.save(new StudentProfile(otherTutor.getId(), "Другой ученик"));
            assertThat(callPayload(token, session, "get_student_share_link", Map.of("studentId", otherStudent.getId()))
                    .path("code").asText()).isEqualTo("NOT_FOUND");

            var args = Map.<String, Object>of("studentId", studentId, "confirm", true);
            var first = callPayloadAction(token, session, "change_student_share_link", "generate", args).path("sharePath").asText();
            assertThat(first).startsWith("/s/");
            var next = callPayloadAction(token, session, "change_student_share_link", "generate", args).path("sharePath").asText();
            assertThat(next).startsWith("/s/").isNotEqualTo(first);
            assertThat(portalGet(first, "").getStatusCode().value()).isEqualTo(404);
            assertThat(portalGet(next, "").getStatusCode().value()).isEqualTo(200);
            var filePath = "/materials/" + materialId + "/file?download=true";
            assertThat(portalGet(next, filePath).getBody()).isEqualTo("Hello");
            assertThat(callPayloadAction(token, session, "change_student_share_link", "revoke", args).path("active").asBoolean()).isFalse();
            assertThat(portalGet(next, filePath).getStatusCode().value()).isEqualTo(404);
        } finally {
            callPayload(token, session, "delete_material", Map.of("materialId", materialId, "confirm", true));
            callPayloadAction(token, session, "edit_student_courses", "delete", Map.of("courseId", courseId, "confirm", true));
            callPayloadAction(token, session, "edit_templates", "delete", Map.of("templateId", templateId, "confirm", true));
        }
    }

    private ResponseEntity<String> portalGet(String sharePath, String suffix) {
        return restTemplate.getForEntity("/api/v1/portal/" + sharePath.substring("/s/".length()) + suffix, String.class);
    }

    private JsonNode callPayloadAction(String token, String session, String tool, String action,
                                       Map<String, Object> args) throws Exception {
        return callPayload(token, session, tool, operation(action, args));
    }

    private JsonNode callToolAction(String token, String session, String tool, String action,
                                    Map<String, Object> args) throws Exception {
        return callTool(token, session, tool, operation(action, args));
    }

    private static Map<String, Object> operation(String action, Map<String, Object> args) {
        var operation = new java.util.LinkedHashMap<>(args);
        operation.put("action", action);
        return Map.of("operation", operation);
    }

    private JsonNode callPayload(String token, String session, String tool, Map<String, Object> args) throws Exception {
        var result = callTool(token, session, tool, args);
        return objectMapper.readTree(result.path("content").get(0).path("text").asText());
    }

    @Test
    void revokedTokenIsRejectedImmediately() throws Exception {
        var token = createToken("Отзываемый", List.of("list_students"));
        var sessionId = initialize(token, "2025-06-18").headers()
                .firstValue("Mcp-Session-Id").orElseThrow();

        revokeTokenFromList(token);

        assertThat(initialize(token, "2025-06-18").statusCode()).isEqualTo(401);
        var toolsCall = postMcp(token, sessionId, """
                {"jsonrpc":"2.0","id":9,"method":"tools/list"}
                """);
        assertThat(toolsCall.statusCode()).isEqualTo(401);
    }

    // ---------- HTTP helpers ----------

    private String createToken(String name, List<String> allowedTools) throws Exception {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setBearerAuth(tutorAccessToken);
        ResponseEntity<String> response = restTemplate.exchange(
                "/api/v1/mcp/tokens",
                HttpMethod.POST,
                new HttpEntity<>(Map.of("name", name, "allowedTools", allowedTools), headers),
                String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(201);
        return objectMapper.readTree(response.getBody()).path("token").asText();
    }

    private void revokeTokenFromList(String token) throws Exception {
        var listHeaders = new HttpHeaders();
        listHeaders.setBearerAuth(tutorAccessToken);
        ResponseEntity<String> list = restTemplate.exchange(
                "/api/v1/mcp/tokens", HttpMethod.GET, new HttpEntity<>(listHeaders), String.class);
        assertThat(list.getStatusCode().value()).isEqualTo(200);
        var prefix = token.substring(0, 12);
        long tokenId = -1;
        for (JsonNode item : objectMapper.readTree(list.getBody()).path("tokens")) {
            if (item.path("tokenPrefix").asText().equals(prefix)) {
                tokenId = item.path("id").asLong();
            }
        }
        assertThat(tokenId).isPositive();
        var patch = HttpRequest.newBuilder(
                        URI.create("http://localhost:" + port + "/api/v1/mcp/tokens/" + tokenId))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + tutorAccessToken)
                .method("PATCH", HttpRequest.BodyPublishers.ofString("{\"revoked\": true}"))
                .build();
        var updated = http.send(patch, HttpResponse.BodyHandlers.ofString());
        assertThat(updated.statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> initialize(String token, String protocolVersion) throws Exception {
        String protocol = protocolVersion == null ? "2025-06-18" : protocolVersion;
        return postMcp(token, null, """
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{
                  "protocolVersion":"%s",
                  "capabilities":{},
                  "clientInfo":{"name":"integration-test","version":"1.0"}
                }}
                """.formatted(protocol));
    }

    private List<String> listTools(String token, String sessionId) throws Exception {
        var response = postMcp(token, sessionId, """
                {"jsonrpc":"2.0","id":2,"method":"tools/list"}
                """);
        assertThat(response.statusCode()).isEqualTo(200);
        var result = parseMcpBody(response).path("result").path("tools");
        var names = new ArrayList<String>();
        result.forEach(tool -> names.add(tool.path("name").asText()));
        return names;
    }

    private JsonNode callTool(String token, String sessionId, String name, Map<String, Object> arguments)
            throws Exception {
        var request = objectMapper.writeValueAsString(Map.of(
                "jsonrpc", "2.0",
                "id", 3,
                "method", "tools/call",
                "params", Map.of("name", name, "arguments", arguments)));
        var response = postMcp(token, sessionId, request);
        assertThat(response.statusCode()).isEqualTo(200);
        return parseMcpBody(response).path("result");
    }

    private HttpResponse<String> postMcp(String token, String sessionId, String json) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/mcp"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(json));
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (sessionId != null) {
            builder.header("Mcp-Session-Id", sessionId);
        }
        return http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode parseMcpBody(HttpResponse<String> response) throws Exception {
        var body = response.body();
        if (body != null && body.contains("data:")) {
            for (var line : body.split("\n")) {
                if (line.startsWith("data:")) {
                    return objectMapper.readTree(line.substring("data:".length()).trim());
                }
            }
        }
        return objectMapper.readTree(body);
    }
}
