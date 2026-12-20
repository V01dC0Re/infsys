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
import com.infsys.schedule.application.SlotFinderService;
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
        return catalog.find(name).orElseThrow().handler().handle(CONTEXT, arguments);
    }

    @Test
    void exposesOnlyConfigurableReadAndWriteTools() {
        assertThat(catalog.toolNames()).containsExactly(
                "list_students",
                "get_student_curriculum",
                "list_lessons",
                "find_free_slots",
                "daily_preparation",
                "list_templates",
                "get_template",
                "list_materials",
                "create_lesson",
                "reschedule_lesson",
                "cancel_lesson",
                "complete_lesson",
                "update_preparation_checklist");
        assertThat(catalog.catalog())
                .filteredOn(info -> info.group() == McpToolGroup.READ)
                .hasSize(8);
        assertThat(catalog.catalog())
                .filteredOn(info -> info.group() == McpToolGroup.WRITE)
                .hasSize(5);
        assertThat(catalog.tools()).allSatisfy(tool -> {
            assertThat(tool.inputSchema()).containsEntry("type", "object")
                    .containsEntry("additionalProperties", false);
            assertThat(tool.description()).isNotBlank();
        });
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
        when(slotFinderService.search(TUTOR_ID, from, to, Duration.ofMinutes(60), 7L))
                .thenReturn(new SlotFinderService.SlotSearchResult(
                        "Europe/Moscow", 5, java.time.LocalTime.of(8, 0), java.time.LocalTime.of(23, 0),
                        List.of(new FreeSlot(Instant.parse("2026-12-21T09:00:00Z"),
                                Instant.parse("2026-12-21T10:00:00Z")))));

        var result = call("find_free_slots", Map.of(
                "from", "2026-12-21T10:00:00+03:00",
                "to", "2026-12-21T18:00:00+03:00",
                "durationMinutes", 60,
                "excludeLessonId", 7));

        assertThat(result).isInstanceOf(SlotFinderService.SlotSearchResult.class);
        verify(slotFinderService).search(TUTOR_ID, from, to, Duration.ofMinutes(60), 7L);

        assertThatThrownBy(() -> call("find_free_slots", Map.of(
                "from", "2026-12-21T10:00:00+03:00",
                "to", "2026-12-21T18:00:00+03:00",
                "durationMinutes", -15)))
                .isInstanceOf(McpArguments.McpArgumentException.class);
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
