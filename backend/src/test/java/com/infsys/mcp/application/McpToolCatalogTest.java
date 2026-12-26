package com.infsys.mcp.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.infsys.curriculum.application.CourseTemplateService;
import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.curriculum.application.StudentCourseView;
import com.infsys.materials.application.MaterialService;
import com.infsys.materials.application.MaterialView;
import com.infsys.preparation.application.PreparationService;
import com.infsys.preparation.application.PreparationService.DailyPreparationView;
import com.infsys.preparation.application.PreparationService.PreparationLessonView;
import com.infsys.schedule.application.FreeSlot;
import com.infsys.schedule.application.LessonApplicationService;
import com.infsys.schedule.application.LessonView;
import com.infsys.schedule.application.RecurringRuleService;
import com.infsys.schedule.application.SlotFinderService;
import com.infsys.schedule.domain.RecurrenceType;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.students.application.StudentService;
import com.infsys.students.application.StudentSummary;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class McpToolCatalogTest {
    private static final long TUTOR_ID = 42L;
    private static final McpToolContext CONTEXT =
            new McpToolContext(TUTOR_ID, 1L, Set.of("list_students", "list_lessons", "create_lesson"));

    @Mock private StudentService studentService;
    @Mock private StudentCourseService courseService;
    @Mock private LessonApplicationService lessonService;
    @Mock private SlotFinderService slotFinderService;
    @Mock private RecurringRuleService recurringRuleService;
    @Mock private PreparationService preparationService;
    @Mock private CourseTemplateService templateService;
    @Mock private MaterialService materialService;

    private ValidatorFactory validatorFactory;
    private McpToolCatalog catalog;

    @BeforeEach
    void setUp() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        var mapper = new ObjectMapper().registerModule(new JavaTimeModule());
        catalog = new McpToolCatalog(
                studentService,
                courseService,
                lessonService,
                slotFinderService,
                recurringRuleService,
                preparationService,
                templateService,
                materialService,
                mapper,
                validatorFactory.getValidator());
    }

    @AfterEach
    void tearDown() {
        validatorFactory.close();
    }

    private Object call(String name, Map<String, Object> arguments) {
        var permission = catalog.catalog().stream().filter(item -> item.name().equals(name)).findFirst().orElseThrow();
        if (permission.action() != null) {
            var operation = new java.util.LinkedHashMap<>(arguments);
            operation.put("action", permission.action());
            var context = new McpToolContext(TUTOR_ID, 1L, Set.of(name));
            return catalog.find(permission.toolName()).orElseThrow().handler().handle(context, Map.of("operation", operation));
        }
        return catalog.find(name).orElseThrow().handler().handle(CONTEXT, arguments);
    }

    @Test
    void exposesOnlyConfigurableReadAndWriteTools() {
        assertThat(catalog.permissionNames()).containsExactly(
                "list_students",
                "get_student_curriculum",
                "list_lessons",
                "find_free_slots",
                "list_recurring_rules",
                "daily_preparation",
                "list_templates",
                "get_template",
                "list_materials",
                "create_lesson",
                "reschedule_lesson",
                "cancel_lesson",
                "complete_lesson",
                "assign_lesson_topics",
                "create_recurring_rule",
                "create_recurring_rules_batch",
                "extend_recurring_rule",
                "delete_recurring_rule",
                "create_student",
                "update_student",
                "update_preparation_checklist",
                "create_template",
                "update_template",
                "delete_template",
                "add_template_lesson",
                "update_template_lesson",
                "archive_template_lesson",
                "restore_template_lesson",
                "reorder_template_lessons",
                "create_student_course",
                "update_student_course",
                "reset_student_course",
                "delete_student_course",
                "add_course_lesson",
                "update_course_lesson",
                "reset_course_lesson",
                "delete_course_lesson",
                "reorder_course_lessons",
                "complete_course_lesson",
                "detach_course_lesson",
                "add_template_lessons_to_course",
                "sync_course_order",
                "distribute_course",
                "upload_material",
                "download_material",
                "delete_material",
                "attach_template_material",
                "detach_template_material",
                "attach_template_lesson_material",
                "detach_template_lesson_material",
                "attach_course_material",
                "detach_course_material",
                "attach_course_lesson_material",
                "detach_course_lesson_material",
                "get_student_share_link",
                "generate_student_share_link",
                "revoke_student_share_link");
        assertThat(catalog.catalog())
                .filteredOn(info -> info.group() == McpToolGroup.READ)
                .hasSize(10);
        assertThat(catalog.catalog())
                .filteredOn(info -> info.group() == McpToolGroup.WRITE)
                .hasSize(32);
        assertThat(catalog.catalog())
                .filteredOn(info -> info.group() == McpToolGroup.DANGEROUS)
                .extracting(McpToolDefinition.McpToolInfo::name)
                .containsExactlyInAnyOrder("cancel_lesson", "complete_lesson", "delete_recurring_rule",
                        "delete_template", "archive_template_lesson", "reset_student_course", "delete_student_course",
                        "reset_course_lesson", "delete_course_lesson", "complete_course_lesson", "detach_course_lesson",
                        "delete_material", "get_student_share_link", "generate_student_share_link", "revoke_student_share_link");
        assertThat(catalog.tools()).hasSize(30).allSatisfy(tool -> {
            assertThat(tool.inputSchema()).containsEntry("type", "object")
                    .containsEntry("additionalProperties", false);
            assertThat(tool.description()).isNotBlank();
        });
    }

    @Test
    void shareLinkToolsSeparateReadingFromConfirmedMutations() {
        var active = new StudentSummary(2L, "Анна", null, null, "active-token");
        var inactive = new StudentSummary(2L, "Анна", null, null);
        when(studentService.requireOwned(TUTOR_ID, 2L)).thenReturn(active);
        when(studentService.generateShareToken(TUTOR_ID, 2L)).thenReturn(active);
        when(studentService.revokeShareToken(TUTOR_ID, 2L)).thenReturn(inactive);
        var args = Map.<String, Object>of("studentId", 2, "confirm", true);
        assertThat(call("get_student_share_link", Map.of("studentId", 2)))
                .isEqualTo(new McpStudentLinkTools.ShareLink(2, true, "/s/active-token"));
        assertThat(call("generate_student_share_link", args))
                .isEqualTo(new McpStudentLinkTools.ShareLink(2, true, "/s/active-token"));
        assertThat(call("revoke_student_share_link", args))
                .isEqualTo(new McpStudentLinkTools.ShareLink(2, false, null));
        assertThatThrownBy(() -> call("revoke_student_share_link", Map.of("studentId", 2, "confirm", false)))
                .isInstanceOf(McpArguments.McpArgumentException.class);
    }

    @Test
    void materialToolsRejectInvalidDataAndDelegateWithTutorContext() {
        when(materialService.loadForDownload(TUTOR_ID, 7L, true)).thenReturn(new MaterialService.DownloadPayload(
                "test.txt", "application/octet-stream", false, 3,
                new org.springframework.core.io.ByteArrayResource(new byte[]{1, 2, 3})));
        assertThat(call("download_material", Map.of("materialId", 7)))
                .isEqualTo(new McpMaterialTools.Download("test.txt", 3, "AQID"));
        call("upload_material", Map.of("filename", "test.txt", "contentBase64", "AQID"));
        verify(materialService).upload(eq(TUTOR_ID), eq("test.txt"), eq(null), eq(3L), any());
        call("attach_course_lesson_material", Map.of("courseId", 5, "lessonId", 6, "materialId", 7));
        verify(courseService).attachLessonMaterial(TUTOR_ID, 5L, 6L, 7L);
        assertThatThrownBy(() -> call("upload_material", Map.of("filename", "test.txt", "contentBase64", "???")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("Base64");
        assertThatThrownBy(() -> call("delete_material", Map.of("materialId", 7)))
                .isInstanceOf(McpArguments.McpArgumentException.class);
        call("delete_material", Map.of("materialId", 7, "confirm", true));
        verify(materialService).deleteMaterial(TUTOR_ID, 7L);
    }

    @Test
    void curriculumWritesKeepExactOrderAndRequireDeletionConfirmation() {
        call("update_course_lesson", Map.of("courseId", 2, "lessonId", 3, "description", ""));
        call("reorder_template_lessons", Map.of("templateId", 7, "lessonIds", List.of(9, 8, 10)));
        call("create_student_course", Map.of("studentId", 2, "templateId", 7));
        call("delete_course_lesson", Map.of("courseId", 2, "lessonId", 3, "confirm", true));
        verify(courseService).updateLessonContent(TUTOR_ID, 2L, 3L, null, "");
        verify(templateService).reorderLessons(TUTOR_ID, 7L, List.of(9L, 8L, 10L));
        verify(courseService).createCourse(TUTOR_ID, 2L, 7L, null);
        verify(courseService).deleteLesson(TUTOR_ID, 2L, 3L, false);
        assertThatThrownBy(() -> call("delete_template", Map.of("templateId", 7, "confirm", false)))
                .isInstanceOf(McpArguments.McpArgumentException.class);
        assertThatThrownBy(() -> call("add_course_lesson", Map.of("courseId", 7, "title", " ")))
                .isInstanceOf(McpArguments.McpArgumentException.class);
    }

    @Test
    void listStudentsReturnsCompactViewsWithDisplayName() {
        when(studentService.listForTutor(TUTOR_ID)).thenReturn(List.of(
                new StudentSummary(1L, "Анна", "Соколова", "ОГЭ"),
                new StudentSummary(2L, "Марк", null, null)));

        var result = (McpViews.StudentsView) call("list_students", Map.of());

        assertThat(result.students()).extracting(McpViews.StudentView::displayName)
                .containsExactly("Анна Соколова", "Марк");
        assertThat(result.students().get(1).notes()).isNull();
    }

    @Test
    void getStudentCurriculumValidatesStudentIdAndPassesTutor() {
        when(courseService.getStudentCurriculum(TUTOR_ID, 3L))
                .thenReturn(new StudentCourseView.StudentCurriculumView(3L, List.of(), List.of()));

        var result = call("get_student_curriculum", Map.of("studentId", 3));

        assertThat(result).isInstanceOf(StudentCourseView.StudentCurriculumView.class);
        verify(courseService).getStudentCurriculum(TUTOR_ID, 3L);

        assertThatThrownBy(() -> call("get_student_curriculum", Map.of()))
                .isInstanceOf(McpArguments.McpArgumentException.class)
                .satisfies(exception -> {
                    var error = ((McpArguments.McpArgumentException) exception).getError();
                    assertThat(error.code()).isEqualTo("VALIDATION_ERROR");
                    assertThat(error.fieldErrors()).containsKey("studentId");
                });
    }

    @Test
    void listLessonsConvertsOffsetsToInstantsAndDropsTutorId() {
        var start = Instant.parse("2026-12-21T07:00:00Z");
        var end = Instant.parse("2026-12-21T08:00:00Z");
        when(lessonService.getCalendar(eq(TUTOR_ID), any(), any(), eq(true)))
                .thenReturn(new LessonApplicationService.CalendarView(TUTOR_ID, "Europe/Moscow", 5,
                        List.of(new LessonView(10L, 2L, "Анна", start, end, LessonStatus.SCHEDULED,
                                0, null, null, List.of()))));

        var result = (McpViews.CalendarView) call("list_lessons", Map.of(
                "from", "2026-12-21T10:00:00+03:00",
                "to", "2026-12-22T10:00:00+03:00",
                "includeCancelled", true));

        assertThat(result.lessons()).hasSize(1);
        assertThat(result.timeZone()).isEqualTo("Europe/Moscow");
        verify(lessonService).getCalendar(TUTOR_ID,
                Instant.parse("2026-12-21T07:00:00Z"),
                Instant.parse("2026-12-22T07:00:00Z"),
                true);

        assertThatThrownBy(() -> call("list_lessons", Map.of("from", "2026-12-21T10:00:00+03:00")))
                .isInstanceOf(McpArguments.McpArgumentException.class);
        assertThatThrownBy(() -> call("list_lessons", Map.of("from", "завтра", "to", "послезавтра")))
                .isInstanceOf(McpArguments.McpArgumentException.class)
                .satisfies(exception -> assertThat(((McpArguments.McpArgumentException) exception)
                        .getError().code()).isEqualTo("BAD_REQUEST"));
    }

    @Test
    void findFreeSlotsUsesDurationAndExcludeLessonId() {
        var from = Instant.parse("2026-12-21T07:00:00Z");
        var to = Instant.parse("2026-12-21T15:00:00Z");
        when(slotFinderService.search(TUTOR_ID, from, to, Duration.ofMinutes(60), 7L, 20))
                .thenReturn(new SlotFinderService.SlotSearchResult(
                        "Europe/Moscow", 20, java.time.LocalTime.of(8, 0), java.time.LocalTime.of(23, 0),
                        List.of(new FreeSlot(Instant.parse("2026-12-21T09:00:00Z"),
                                Instant.parse("2026-12-21T10:00:00Z")))));

        var result = call("find_free_slots", Map.of(
                "from", "2026-12-21T10:00:00+03:00",
                "to", "2026-12-21T18:00:00+03:00",
                "durationMinutes", 60,
                "excludeLessonId", 7, "bufferMinutes", 20));

        assertThat(result).isInstanceOf(SlotFinderService.SlotSearchResult.class);
        verify(slotFinderService).search(TUTOR_ID, from, to, Duration.ofMinutes(60), 7L, 20);

        assertThatThrownBy(() -> call("find_free_slots", Map.of(
                "from", "2026-12-21T10:00:00+03:00",
                "to", "2026-12-21T18:00:00+03:00",
                "durationMinutes", -15)))
                .isInstanceOf(McpArguments.McpArgumentException.class);
    }

    @Test
    void recurringToolsUseOwnedServicesAndValidateNestedRules() {
        var start = LocalDate.of(2026, 12, 21);
        var time = LocalTime.of(16, 30);
        var rule = Map.<String, Object>of("studentId", 2, "courseId", 5, "recurrenceType", "WEEKLY",
                "daysOfWeek", List.of(1, 4), "localTime", "16:30", "timezone", "Europe/Moscow",
                "startsOn", start.toString(), "durationMinutes", 45);
        var spec = new RecurringRuleService.RuleSpec(2L, RecurrenceType.WEEKLY, null, List.of((short) 1, (short) 4),
                time, "Europe/Moscow", 45, start, null, 5L);

        call("list_recurring_rules", Map.of("studentId", 2));
        call("create_recurring_rule", rule);
        call("create_recurring_rules_batch", Map.of("rules", List.of(rule)));
        call("extend_recurring_rule", Map.of("ruleId", 9));
        call("delete_recurring_rule", Map.of("ruleId", 9, "cancelFuture", false));

        verify(recurringRuleService).listRules(TUTOR_ID, 2L);
        verify(recurringRuleService).createRule(TUTOR_ID, 2L, RecurrenceType.WEEKLY, null, spec.daysOfWeek(), time,
                "Europe/Moscow", 45, start, null, 5L);
        verify(recurringRuleService).createRulesBatch(TUTOR_ID, List.of(spec));
        verify(recurringRuleService).extendRule(TUTOR_ID, 9L);
        verify(recurringRuleService).deleteRule(TUTOR_ID, 9L, false);
        assertThatThrownBy(() -> call("create_recurring_rules_batch", Map.of("rules", List.of(Map.of("studentId", 2)))))
                .isInstanceOf(McpArguments.McpArgumentException.class);
        assertThatThrownBy(() -> call("delete_recurring_rule", Map.of("ruleId", 9)))
                .isInstanceOf(McpArguments.McpArgumentException.class);
    }

    @Test
    void topicAssignmentPreservesOrderAndRequiresVersionAndExplicitList() {
        call("assign_lesson_topics", Map.of("lessonId", 20, "version", 3, "lessonIds", List.of(8, 4)));
        call("assign_lesson_topics", Map.of("lessonId", 20, "version", 3, "lessonIds", List.of()));
        verify(courseService).assignClassTopics(TUTOR_ID, 20L, List.of(8L, 4L), 3);
        verify(courseService).assignClassTopics(TUTOR_ID, 20L, List.of(), 3);
        assertThatThrownBy(() -> call("assign_lesson_topics", Map.of("lessonId", 20, "lessonIds", List.of())))
                .isInstanceOf(McpArguments.McpArgumentException.class);
        assertThatThrownBy(() -> call("assign_lesson_topics", Map.of("lessonId", 20, "version", 3)))
                .isInstanceOf(McpArguments.McpArgumentException.class);
    }

    @Test
    void createsAndUpdatesStudentWithoutReturningShareToken() {
        var summary = new StudentSummary(2L, "Анна", null, "Заметка", "secret");
        when(studentService.createStudent(TUTOR_ID, "Анна", null, "Заметка")).thenReturn(summary);
        when(studentService.updateStudent(TUTOR_ID, 2L, "Анна", null, "Заметка")).thenReturn(summary);
        var created = call("create_student", Map.of("firstName", "Анна", "notes", "Заметка"));
        var updated = call("update_student", Map.of("studentId", 2, "firstName", "Анна", "notes", "Заметка"));
        assertThat(created).isEqualTo(new McpViews.StudentView(2L, "Анна", "Анна", null, "Заметка"));
        assertThat(updated).isEqualTo(created);
    }

    @Test
    void dailyPreparationParsesLocalDateAndDefaultsToNull() {
        when(preparationService.getDailyPreparation(TUTOR_ID, null))
                .thenReturn(new DailyPreparationView(LocalDate.of(2026, 12, 21), "Europe/Moscow",
                        0, 0, 0, 0, List.of()));
        when(preparationService.getDailyPreparation(TUTOR_ID, LocalDate.of(2026, 12, 22)))
                .thenReturn(new DailyPreparationView(LocalDate.of(2026, 12, 22), "Europe/Moscow",
                        0, 0, 0, 0, List.of()));

        call("daily_preparation", Map.of());
        call("daily_preparation", Map.of("date", "2026-12-22"));

        verify(preparationService).getDailyPreparation(TUTOR_ID, null);
        verify(preparationService).getDailyPreparation(TUTOR_ID, LocalDate.of(2026, 12, 22));
    }

    @Test
    void listTemplatesAndMaterialsPassTutor() {
        when(templateService.listTemplates(TUTOR_ID)).thenReturn(List.of());
        when(materialService.listLibrary(TUTOR_ID))
                .thenReturn(new MaterialView.MaterialLibraryView(0, 100, List.of()));

        assertThat(call("list_templates", Map.of())).isInstanceOf(McpViews.TemplatesView.class);
        assertThat(call("list_materials", Map.of())).isInstanceOf(MaterialView.MaterialLibraryView.class);
    }

    @Test
    void createLessonWithAndWithoutCourse() {
        var start = Instant.parse("2026-12-21T07:00:00Z");
        var end = Instant.parse("2026-12-21T08:00:00Z");
        var view = new LessonView(10L, 2L, "Анна", start, end, LessonStatus.SCHEDULED,
                0, null, null, List.of());
        when(lessonService.createLesson(TUTOR_ID, 2L, start, end)).thenReturn(view);
        when(lessonService.createLesson(TUTOR_ID, 2L, start, end, 5L, true)).thenReturn(view);

        call("create_lesson", Map.of(
                "studentId", 2,
                "startAt", "2026-12-21T10:00:00+03:00",
                "endAt", "2026-12-21T11:00:00+03:00"));
        call("create_lesson", Map.of(
                "studentId", 2,
                "startAt", "2026-12-21T10:00:00+03:00",
                "endAt", "2026-12-21T11:00:00+03:00",
                "courseId", 5,
                "fillUpcomingEmpty", true));

        verify(lessonService).createLesson(TUTOR_ID, 2L, start, end);
        verify(lessonService).createLesson(TUTOR_ID, 2L, start, end, 5L, true);
    }

    @Test
    void rescheduleCancelCompleteAndChecklistPassVersion() {
        var start = Instant.parse("2026-12-21T07:00:00Z");
        var end = Instant.parse("2026-12-21T08:00:00Z");
        var view = new LessonView(10L, 2L, "Анна", start, end, LessonStatus.SCHEDULED,
                3, null, null, List.of());
        when(lessonService.rescheduleLesson(TUTOR_ID, 10L, 3, start, end)).thenReturn(view);
        when(lessonService.cancelLesson(TUTOR_ID, 10L, 3)).thenReturn(view);
        when(lessonService.completeLesson(TUTOR_ID, 10L, 3)).thenReturn(view);
        when(preparationService.updateChecklist(TUTOR_ID, 10L, 3, true, false, true, false))
                .thenReturn(new PreparationLessonView(10L, 2L, "Анна", start, end,
                        LessonStatus.SCHEDULED, 4, true, false, true, false, 2, null,
                        List.of(new LessonTopicSummary(1L, "Тема", 0, (short) 0, false))));

        call("reschedule_lesson", Map.of(
                "lessonId", 10,
                "version", 3,
                "startAt", "2026-12-21T10:00:00+03:00",
                "endAt", "2026-12-21T11:00:00+03:00"));
        call("cancel_lesson", Map.of("lessonId", 10, "version", 3));
        call("complete_lesson", Map.of("lessonId", 10, "version", 3));
        call("update_preparation_checklist", Map.of(
                "lessonId", 10,
                "version", 3,
                "homeworkChecked", true,
                "materialsReady", false,
                "linksAttached", true,
                "homeworkFormulated", false));

        verify(lessonService).rescheduleLesson(TUTOR_ID, 10L, 3, start, end);
        verify(lessonService).cancelLesson(TUTOR_ID, 10L, 3);
        verify(lessonService).completeLesson(TUTOR_ID, 10L, 3);
        verify(preparationService).updateChecklist(TUTOR_ID, 10L, 3, true, false, true, false);

        assertThatThrownBy(() -> call("update_preparation_checklist", Map.of(
                "lessonId", 10, "version", 3, "homeworkChecked", true)))
                .isInstanceOf(McpArguments.McpArgumentException.class)
                .satisfies(exception -> {
                    var error = ((McpArguments.McpArgumentException) exception).getError();
                    assertThat(error.code()).isEqualTo("VALIDATION_ERROR");
                    assertThat(error.fieldErrors()).containsKeys(
                            "materialsReady", "linksAttached", "homeworkFormulated");
                });
    }
}
