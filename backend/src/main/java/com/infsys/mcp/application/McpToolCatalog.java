package com.infsys.mcp.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.infsys.curriculum.application.CourseTemplateService;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.materials.application.MaterialService;
import com.infsys.preparation.application.PreparationService;
import com.infsys.schedule.application.LessonApplicationService;
import com.infsys.schedule.application.SlotFinderService;
import com.infsys.students.application.StudentService;
import jakarta.validation.Validator;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Каталог MCP-инструментов преподавателя.
 *
 * <p>Каждый инструмент — тонкий адаптер над application-сервисом: правила
 * владения, пересечения занятий, версии и заморозка пройденных уроков
 * остаются в сервисах и БД, здесь только разбор аргументов и сериализация.
 */
@Component
public class McpToolCatalog {
    private final StudentService studentService;
    private final StudentCourseService courseService;
    private final LessonApplicationService lessonService;
    private final SlotFinderService slotFinderService;
    private final PreparationService preparationService;
    private final CourseTemplateService templateService;
    private final MaterialService materialService;
    private final McpArguments arguments;
    private final List<McpToolDefinition> tools;
    private final Map<String, McpToolDefinition> toolsByName;

    public McpToolCatalog(StudentService studentService,
                          StudentCourseService courseService,
                          LessonApplicationService lessonService,
                          SlotFinderService slotFinderService,
                          PreparationService preparationService,
                          CourseTemplateService templateService,
                          MaterialService materialService,
                          ObjectMapper objectMapper,
                          Validator validator) {
        this.studentService = studentService;
        this.courseService = courseService;
        this.lessonService = lessonService;
        this.slotFinderService = slotFinderService;
        this.preparationService = preparationService;
        this.templateService = templateService;
        this.materialService = materialService;
        this.arguments = new McpArguments(objectMapper, validator);
        this.tools = buildTools();
        this.toolsByName = tools.stream()
                .collect(Collectors.toMap(McpToolDefinition::name, Function.identity(),
                        (first, second) -> first, LinkedHashMap::new));
    }

    public List<McpToolDefinition> tools() {
        return tools;
    }

    public Optional<McpToolDefinition> find(String name) {
        return Optional.ofNullable(toolsByName.get(name));
    }

    public List<String> toolNames() {
        return tools.stream().map(McpToolDefinition::name).toList();
    }

    public List<McpToolDefinition.McpToolInfo> catalog() {
        return tools.stream().map(McpToolDefinition::info).toList();
    }

    private List<McpToolDefinition> buildTools() {
        return List.of(
                new McpToolDefinition(
                        "list_students",
                        "Список учеников",
                        "Возвращает всех учеников преподавателя: id, имя для показа, имя, фамилию и заметки. "
                                + "Используй в начале работы, чтобы узнать id ученика.",
                        McpToolGroup.READ,
                        schema(props(), List.of()),
                        (context, raw) -> new McpViews.StudentsView(
                                studentService.listForTutor(context.tutorId()).stream()
                                        .map(McpViews.StudentView::from)
                                        .toList())),
                new McpToolDefinition(
                        "get_student_curriculum",
                        "План ученика",
                        "Возвращает курсы ученика с уроками, их прохождением, материалами и привязкой к занятиям, "
                                + "а также список предстоящих занятий ученика.",
                        McpToolGroup.READ,
                        schema(props(
                                "studentId", integer("ID ученика")), List.of("studentId")),
                        (context, raw) -> {
                            var args = arguments.parse(raw, StudentIdArgs.class);
                            return courseService.getStudentCurriculum(context.tutorId(), args.studentId());
                        }),
                new McpToolDefinition(
                        "list_lessons",
                        "Расписание за период",
                        "Возвращает занятия преподавателя за период (учитываются буфер, отменённые по флагу). "
                                + "Даты — ISO-8601 со смещением, например 2026-12-21T00:00:00+03:00; "
                                + "диапазон не больше 31 дня. Время в ответе — UTC Instant.",
                        McpToolGroup.READ,
                        schema(props(
                                "from", dateTime("Начало периода, ISO-8601 со смещением"),
                                "to", dateTime("Конец периода, ISO-8601 со смещением"),
                                "includeCancelled", bool("Включить отменённые занятия (по умолчанию false)")),
                                List.of("from", "to")),
                        (context, raw) -> {
                            var args = arguments.parse(raw, ListLessonsArgs.class);
                            var calendar = lessonService.getCalendar(
                                    context.tutorId(),
                                    args.from().toInstant(),
                                    args.to().toInstant(),
                                    Boolean.TRUE.equals(args.includeCancelled()));
                            return new McpViews.CalendarView(
                                    calendar.timeZone(), calendar.bufferMinutes(), calendar.lessons());
                        }),
                new McpToolDefinition(
                        "find_free_slots",
                        "Свободные окна",
                        "Ищет свободные окна для занятия заданной длительности на период (не больше 31 дня) "
                                + "с учётом буфера и рабочего дня. Даты — ISO-8601 со смещением.",
                        McpToolGroup.READ,
                        schema(props(
                                "from", dateTime("Начало периода, ISO-8601 со смещением"),
                                "to", dateTime("Конец периода, ISO-8601 со смещением"),
                                "durationMinutes", integer("Нужная длительность занятия в минутах"),
                                "excludeLessonId", integer("ID переносимого занятия, которое не считается занятым")),
                                List.of("from", "to", "durationMinutes")),
                        (context, raw) -> {
                            var args = arguments.parse(raw, FreeSlotsArgs.class);
                            return slotFinderService.search(
                                    context.tutorId(),
                                    args.from().toInstant(),
                                    args.to().toInstant(),
                                    Duration.ofMinutes(args.durationMinutes()),
                                    args.excludeLessonId());
                        }),
                new McpToolDefinition(
                        "daily_preparation",
                        "Подготовка на день",
                        "Возвращает чек-лист подготовки по занятиям на дату (по умолчанию сегодня): "
                                + "флаги готовности, версию занятия и темы. Дату передавай как YYYY-MM-DD.",
                        McpToolGroup.READ,
                        schema(props(
                                "date", string("Дата YYYY-MM-DD; по умолчанию сегодня")),
                                List.of()),
                        (context, raw) -> {
                            var args = arguments.parse(raw, DailyPreparationArgs.class);
                            return preparationService.getDailyPreparation(context.tutorId(), args.date());
                        }),
                new McpToolDefinition(
                        "list_templates",
                        "Шаблоны курсов",
                        "Возвращает шаблоны курсов преподавателя с уроками (включая архивные) и материалами.",
                        McpToolGroup.READ,
                        schema(props(), List.of()),
                        (context, raw) -> new McpViews.TemplatesView(
                                templateService.listTemplates(context.tutorId()))),
                new McpToolDefinition(
                        "get_template",
                        "Шаблон курса",
                        "Возвращает один шаблон курса с уроками и материалами.",
                        McpToolGroup.READ,
                        schema(props(
                                "templateId", integer("ID шаблона курса")), List.of("templateId")),
                        (context, raw) -> {
                            var args = arguments.parse(raw, TemplateIdArgs.class);
                            return templateService.getTemplate(context.tutorId(), args.templateId());
                        }),
                new McpToolDefinition(
                        "list_materials",
                        "Библиотека материалов",
                        "Возвращает файлы библиотеки материалов преподавателя и использование квоты.",
                        McpToolGroup.READ,
                        schema(props(), List.of()),
                        (context, raw) -> materialService.listLibrary(context.tutorId())),
                new McpToolDefinition(
                        "create_lesson",
                        "Создать занятие",
                        "Создаёт занятие ученику на указанный интервал. При передаче courseId темы курса "
                                + "распределяются автоматически; fillUpcomingEmpty=true также заполняет "
                                + "ближайшие пустые занятия. Даты — ISO-8601 со смещением. "
                                + "При пересечении вернётся ошибка SLOT_CONFLICT.",
                        McpToolGroup.WRITE,
                        schema(props(
                                "studentId", integer("ID ученика"),
                                "startAt", dateTime("Начало занятия, ISO-8601 со смещением"),
                                "endAt", dateTime("Конец занятия, ISO-8601 со смещением"),
                                "courseId", integer("ID курса ученика (необязательно)"),
                                "fillUpcomingEmpty", bool("Заполнить ближайшие пустые занятия темами курса")),
                                List.of("studentId", "startAt", "endAt")),
                        (context, raw) -> {
                            var args = arguments.parse(raw, CreateLessonArgs.class);
                            if (args.courseId() != null) {
                                return lessonService.createLesson(
                                        context.tutorId(),
                                        args.studentId(),
                                        args.startAt().toInstant(),
                                        args.endAt().toInstant(),
                                        args.courseId(),
                                        Boolean.TRUE.equals(args.fillUpcomingEmpty()));
                            }
                            return lessonService.createLesson(
                                    context.tutorId(),
                                    args.studentId(),
                                    args.startAt().toInstant(),
                                    args.endAt().toInstant());
                        }),
                new McpToolDefinition(
                        "reschedule_lesson",
                        "Перенести занятие",
                        "Переносит занятие на новый интервал. Нужна актуальная версия занятия (поле version "
                                + "из list_lessons или daily_preparation); при устаревшей версии вернётся "
                                + "VERSION_CONFLICT. Даты — ISO-8601 со смещением.",
                        McpToolGroup.WRITE,
                        schema(props(
                                "lessonId", integer("ID занятия"),
                                "version", integer("Текущая версия занятия"),
                                "startAt", dateTime("Новое начало, ISO-8601 со смещением"),
                                "endAt", dateTime("Новый конец, ISO-8601 со смещением")),
                                List.of("lessonId", "version", "startAt", "endAt")),
                        (context, raw) -> {
                            var args = arguments.parse(raw, RescheduleLessonArgs.class);
                            return lessonService.rescheduleLesson(
                                    context.tutorId(),
                                    args.lessonId(),
                                    args.version(),
                                    args.startAt().toInstant(),
                                    args.endAt().toInstant());
                        }),
                new McpToolDefinition(
                        "cancel_lesson",
                        "Отменить занятие",
                        "Отменяет запланированное занятие и возвращает темы курса в очередь. "
                                + "Нужна актуальная версия занятия. Пройденное занятие отменить нельзя.",
                        McpToolGroup.WRITE,
                        schema(props(
                                "lessonId", integer("ID занятия"),
                                "version", integer("Текущая версия занятия")),
                                List.of("lessonId", "version")),
                        (context, raw) -> {
                            var args = arguments.parse(raw, LessonVersionArgs.class);
                            return lessonService.cancelLesson(context.tutorId(), args.lessonId(), args.version());
                        }),
                new McpToolDefinition(
                        "complete_lesson",
                        "Завершить занятие",
                        "Отмечает занятие проведённым. Нужна актуальная версия занятия. "
                                + "Пройденное занятие становится неизменяемым.",
                        McpToolGroup.WRITE,
                        schema(props(
                                "lessonId", integer("ID занятия"),
                                "version", integer("Текущая версия занятия")),
                                List.of("lessonId", "version")),
                        (context, raw) -> {
                            var args = arguments.parse(raw, LessonVersionArgs.class);
                            return lessonService.completeLesson(context.tutorId(), args.lessonId(), args.version());
                        }),
                new McpToolDefinition(
                        "update_preparation_checklist",
                        "Чек-лист подготовки",
                        "Обновляет все четыре флага подготовки к занятию. Передавай актуальную версию занятия "
                                + "и полный набор флагов (значения для неизменяемых бери из daily_preparation).",
                        McpToolGroup.WRITE,
                        schema(props(
                                "lessonId", integer("ID занятия"),
                                "version", integer("Текущая версия занятия"),
                                "homeworkChecked", bool("Домашнее задание проверено"),
                                "materialsReady", bool("Материалы подготовлены"),
                                "linksAttached", bool("Ссылки прикреплены"),
                                "homeworkFormulated", bool("Новое ДЗ сформулировано")),
                                List.of("lessonId", "version", "homeworkChecked", "materialsReady",
                                        "linksAttached", "homeworkFormulated")),
                        (context, raw) -> {
                            var args = arguments.parse(raw, UpdatePreparationArgs.class);
                            return preparationService.updateChecklist(
                                    context.tutorId(),
                                    args.lessonId(),
                                    args.version(),
                                    args.homeworkChecked(),
                                    args.materialsReady(),
                                    args.linksAttached(),
                                    args.homeworkFormulated());
                        })
        );
    }

    // ---------- JSON Schema ----------

    private static Map<String, Object> schema(Map<String, Object> properties, List<String> required) {
        var result = new LinkedHashMap<String, Object>();
        result.put("type", "object");
        result.put("properties", properties);
        if (!required.isEmpty()) {
            result.put("required", required);
        }
        result.put("additionalProperties", false);
        return result;
    }

    private static Map<String, Object> props(Object... pairs) {
        var result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) {
            result.put((String) pairs[i], pairs[i + 1]);
        }
        return result;
    }

    private static Map<String, Object> string(String description) {
        return props("type", "string", "description", description);
    }

    private static Map<String, Object> dateTime(String description) {
        return props("type", "string", "format", "date-time", "description", description);
    }

    private static Map<String, Object> bool(String description) {
        return props("type", "boolean", "description", description);
    }

    private static Map<String, Object> integer(String description) {
        return props("type", "integer", "description", description);
    }

    // ---------- Входные аргументы ----------

    public record StudentIdArgs(
            @NotNull(message = "Укажите ученика")
            @Positive(message = "ID ученика должен быть положительным")
            Long studentId) {
    }

    public record ListLessonsArgs(
            @NotNull(message = "Укажите начало периода")
            OffsetDateTime from,
            @NotNull(message = "Укажите конец периода")
            OffsetDateTime to,
            Boolean includeCancelled) {
    }

    public record FreeSlotsArgs(
            @NotNull(message = "Укажите начало периода")
            OffsetDateTime from,
            @NotNull(message = "Укажите конец периода")
            OffsetDateTime to,
            @NotNull(message = "Укажите длительность занятия")
            @Positive(message = "Длительность занятия должна быть положительной")
            Integer durationMinutes,
            @Positive(message = "ID занятия должен быть положительным")
            Long excludeLessonId) {
    }

    public record DailyPreparationArgs(LocalDate date) {
    }

    public record TemplateIdArgs(
            @NotNull(message = "Укажите шаблон")
            @Positive(message = "ID шаблона должен быть положительным")
            Long templateId) {
    }

    public record CreateLessonArgs(
            @NotNull(message = "Укажите ученика")
            @Positive(message = "ID ученика должен быть положительным")
            Long studentId,
            @NotNull(message = "Укажите начало занятия")
            OffsetDateTime startAt,
            @NotNull(message = "Укажите конец занятия")
            OffsetDateTime endAt,
            @Positive(message = "ID курса должен быть положительным")
            Long courseId,
            Boolean fillUpcomingEmpty) {
    }

    public record RescheduleLessonArgs(
            @NotNull(message = "Укажите занятие")
            @Positive(message = "ID занятия должен быть положительным")
            Long lessonId,
            @NotNull(message = "Укажите версию занятия")
            @PositiveOrZero(message = "Версия занятия не может быть отрицательной")
            Integer version,
            @NotNull(message = "Укажите новое начало занятия")
            OffsetDateTime startAt,
            @NotNull(message = "Укажите новый конец занятия")
            OffsetDateTime endAt) {
    }

    public record LessonVersionArgs(
            @NotNull(message = "Укажите занятие")
            @Positive(message = "ID занятия должен быть положительным")
            Long lessonId,
            @NotNull(message = "Укажите версию занятия")
            @PositiveOrZero(message = "Версия занятия не может быть отрицательной")
            Integer version) {
    }

    public record UpdatePreparationArgs(
            @NotNull(message = "Укажите занятие")
            @Positive(message = "ID занятия должен быть положительным")
            Long lessonId,
            @NotNull(message = "Укажите версию занятия")
            @PositiveOrZero(message = "Версия занятия не может быть отрицательной")
            Integer version,
            @NotNull(message = "Укажите флаг проверки домашнего задания")
            Boolean homeworkChecked,
            @NotNull(message = "Укажите флаг готовности материалов")
            Boolean materialsReady,
            @NotNull(message = "Укажите флаг прикрепления ссылок")
            Boolean linksAttached,
            @NotNull(message = "Укажите флаг формулировки домашнего задания")
            Boolean homeworkFormulated) {
    }
}
