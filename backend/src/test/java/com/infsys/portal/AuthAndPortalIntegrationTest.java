package com.infsys.portal;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.infsys.curriculum.application.CourseTemplateService;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.identity.application.AuthService;
import com.infsys.materials.application.MaterialService;
import com.infsys.schedule.application.LessonApplicationService;
import com.infsys.students.application.StudentService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=${PERSISTENCE_TEST_DB_URL}",
        "spring.datasource.username=${PERSISTENCE_TEST_DB_USERNAME:infsys}",
        "spring.datasource.password=${PERSISTENCE_TEST_DB_PASSWORD:infsys}",
        "app.materials.storage-dir=${java.io.tmpdir}/infsys-portal-it-materials"
})
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "PERSISTENCE_TEST_DB_URL", matches = "jdbc:postgresql:.+")
@Transactional
class AuthAndPortalIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private AuthService authService;
    @Autowired private StudentService studentService;
    @Autowired private CourseTemplateService templateService;
    @Autowired private StudentCourseService courseService;
    @Autowired private LessonApplicationService lessonService;
    @Autowired private MaterialService materialService;

    @Test
    void enforcesTutorAuthIsolationAndSupportsRegisterLoginRefreshLogout() throws Exception {
        mockMvc.perform(get("/api/v1/students"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

        String emailA = "tutor-a-" + UUID.randomUUID() + "@example.test";
        String emailB = "tutor-b-" + UUID.randomUUID() + "@example.test";

        var regA = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "secret123"}
                                """.formatted(emailA)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.user.email").value(emailA))
                .andReturn();

        var regAJson = objectMapper.readTree(regA.getResponse().getContentAsString());
        String tokenA = regAJson.get("accessToken").asText();

        // Повторная регистрация на тот же email запрещена
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "secret123"}
                                """.formatted(emailA)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_EXISTS"));

        // Вход и /me + изоляция репетиторов
        var regB = authService.register(emailB, "secret123");
        var loginB = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email": "%s", "password": "secret123"}
                                """.formatted(emailB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(emailB))
                .andReturn();

        var refreshCookieB = loginB.getResponse().getCookie("infsys_refresh");

        mockMvc.perform(post("/api/v1/students")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"firstName": "УченикА"}
                                """))
                .andExpect(status().isCreated());

        // Репетитор B не видит учеников репетитора A
        mockMvc.perform(get("/api/v1/students")
                        .header("Authorization", "Bearer " + regB.accessToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.students", hasSize(0)));

        // Refresh + logout
        var refreshed = mockMvc.perform(post("/api/v1/auth/refresh").cookie(refreshCookieB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value(emailB))
                .andReturn();
        var rotatedCookie = refreshed.getResponse().getCookie("infsys_refresh");

        mockMvc.perform(post("/api/v1/auth/logout").cookie(rotatedCookie))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/v1/auth/refresh").cookie(rotatedCookie))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void studentPortalMergesMultipleTutorsStreamsVisibleFilesAndInvalidatesRevokedLinks() throws Exception {
        String emailA = "math-" + UUID.randomUUID() + "@example.test";
        String emailB = "english-" + UUID.randomUUID() + "@example.test";
        var tutorA = authService.register(emailA, "pass1234").user();
        var tutorB = authService.register(emailB, "pass1234").user();

        var studentA = studentService.createStudent(tutorA.id(), "Марк", "Ким", "Заметка только для репетитора");
        var studentB = studentService.createStudent(tutorB.id(), "Марк", "Ким", null);

        // Шаблон и скрытый материал у репетитора A
        var tplA = templateService.createTemplate(tutorA.id(), "Алгебра", "Базовый");
        tplA = templateService.addLesson(tutorA.id(), tplA.id(), "Квадратные уравнения", null);
        long tplLessonIdA = tplA.lessons().get(0).id();

        var visibleMat = materialService.upload(
                tutorA.id(), "algebra-notes.txt", "text/plain", 11,
                new ByteArrayInputStream("Hello math!".getBytes(StandardCharsets.UTF_8)));
        var hiddenMat = materialService.upload(
                tutorA.id(), "teacher-key.txt", "text/plain", 6,
                new ByteArrayInputStream("Secret".getBytes(StandardCharsets.UTF_8)));
        var matB = materialService.upload(
                tutorB.id(), "grammar.txt", "text/plain", 7,
                new ByteArrayInputStream("Grammar".getBytes(StandardCharsets.UTF_8)));

        templateService.attachLessonMaterial(tutorA.id(), tplA.id(), tplLessonIdA, visibleMat.id());
        templateService.attachLessonMaterial(tutorA.id(), tplA.id(), tplLessonIdA, hiddenMat.id());

        var courseA = courseService.createCourse(tutorA.id(), studentA.id(), tplA.id(), null);
        long studentLessonIdA = courseA.lessons().get(0).id();
        courseService.detachLessonMaterial(tutorA.id(), courseA.id(), studentLessonIdA, hiddenMat.id());

        var courseB = courseService.createCourse(tutorB.id(), studentB.id(), null, "Английский");
        courseB = courseService.addOwnLesson(tutorB.id(), courseB.id(), "Present Perfect", null);
        courseService.attachMaterial(tutorB.id(), courseB.id(), matB.id());

        var day1 = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.DAYS);
        var day2 = day1.plus(1, ChronoUnit.DAYS);
        var classA = lessonService.createLesson(tutorA.id(), studentA.id(), day1, day1.plus(1, ChronoUnit.HOURS));
        var classB = lessonService.createLesson(tutorB.id(), studentB.id(), day2, day2.plus(1, ChronoUnit.HOURS));
        courseService.assignLessonToClass(tutorA.id(), courseA.id(), studentLessonIdA, classA.id());
        courseService.assignLessonToClass(tutorB.id(), courseB.id(), courseB.lessons().get(0).id(), classB.id());

        // Генерация ссылок
        String tokenA = studentService.generateShareToken(tutorA.id(), studentA.id()).shareToken();
        String tokenB = studentService.generateShareToken(tutorB.id(), studentB.id()).shareToken();

        // Ученик открывает первую ссылку
        var attach1 = mockMvc.perform(post("/api/v1/portal/attach")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"tokenOrUrl": "%s"}
                                """.formatted(tokenA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.portalToken").isNotEmpty())
                .andExpect(jsonPath("$.profiles", hasSize(1)))
                .andExpect(jsonPath("$.courses", hasSize(1)))
                .andExpect(jsonPath("$.courses[0].lessons[0].materials", hasSize(1)))
                .andExpect(jsonPath("$.courses[0].lessons[0].materials[0].originalName").value("algebra-notes.txt"))
                .andReturn();

        String portalToken = objectMapper.readTree(attach1.getResponse().getContentAsString())
                .get("portalToken").asText();

        // Добавляем полную ссылку второго репетитора в тот же кабинет (тот же ученик Марк Ким — разрешено)
        mockMvc.perform(post("/api/v1/portal/attach")
                        .header("X-Portal-Token", portalToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"tokenOrUrl": "http://localhost:5173/s/%s", "strictMerge": true}
                                """.formatted(tokenB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profiles", hasSize(2)))
                .andExpect(jsonPath("$.courses", hasSize(2)))
                .andExpect(jsonPath("$.courses[*].tutorEmail", containsInAnyOrder(emailA, emailB)))
                .andExpect(jsonPath("$.lessons", hasSize(2)));

        // Попытка добавить другого ученика того же репетитора (strictMerge = true) запрещена (409)
        var anotherOfA = studentService.createStudent(tutorA.id(), "Егор", "Волков", null);
        String anotherTokenA = studentService.generateShareToken(tutorA.id(), anotherOfA.id()).shareToken();
        mockMvc.perform(post("/api/v1/portal/attach")
                        .header("X-Portal-Token", portalToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"tokenOrUrl": "%s", "strictMerge": true}
                                """.formatted(anotherTokenA)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PORTAL_STUDENT_MISMATCH"));

        // Попытка добавить другого ученика от третьего репетитора (другое имя) тоже запрещена (409)
        var tutorC = authService.register("chem-" + UUID.randomUUID() + "@example.test", "pass1234").user();
        var differentStudent = studentService.createStudent(tutorC.id(), "Кирилл", "Морозов", null);
        String diffToken = studentService.generateShareToken(tutorC.id(), differentStudent.id()).shareToken();
        mockMvc.perform(post("/api/v1/portal/attach")
                        .header("X-Portal-Token", portalToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"tokenOrUrl": "%s", "strictMerge": true}
                                """.formatted(diffToken)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PORTAL_STUDENT_MISMATCH"));

        // При прямом открытии ссылки другого ученика (strictMerge = false) создаётся отдельный изолированный портал
        mockMvc.perform(post("/api/v1/portal/attach")
                        .header("X-Portal-Token", portalToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"tokenOrUrl": "%s", "strictMerge": false}
                                """.formatted(anotherTokenA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profiles", hasSize(1)))
                .andExpect(jsonPath("$.profiles[0].studentName").value("Егор Волков"));

        // Видимый файл скачивается, а скрытый — недоступен (404)
        mockMvc.perform(get("/api/v1/portal/materials/" + visibleMat.id() + "/file")
                        .param("portalToken", portalToken)
                        .param("download", "true"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().string("Hello math!"));

        mockMvc.perform(get("/api/v1/portal/materials/" + matB.id() + "/file")
                        .param("portalToken", portalToken))
                .andExpect(status().isOk())
                .andExpect(content().string("Grammar"));

        mockMvc.perform(get("/api/v1/portal/materials/" + hiddenMat.id() + "/file")
                        .param("portalToken", portalToken))
                .andExpect(status().isNotFound());

        // Перегенерация ссылки репетитором А отзывает старый доступ
        studentService.generateShareToken(tutorA.id(), studentA.id());
        mockMvc.perform(get("/api/v1/portal")
                        .param("portalToken", portalToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profiles", hasSize(1)))
                .andExpect(jsonPath("$.courses", hasSize(1)))
                .andExpect(jsonPath("$.courses[0].tutorEmail").value(emailB));

        mockMvc.perform(get("/api/v1/portal/materials/" + visibleMat.id() + "/file")
                        .param("portalToken", portalToken))
                .andExpect(status().isNotFound());

        // Отвязка профиля B
        mockMvc.perform(delete("/api/v1/portal/profiles/" + studentB.id())
                        .param("portalToken", portalToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.profiles", hasSize(0)));
    }
}
