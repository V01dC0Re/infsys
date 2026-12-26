package com.infsys.mcp.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.infsys.curriculum.application.CourseTemplateService;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.materials.application.MaterialService;
import com.infsys.preparation.application.PreparationService;
import com.infsys.schedule.application.LessonApplicationService;
import com.infsys.schedule.application.RecurringRuleService;
import com.infsys.schedule.application.SlotFinderService;
import com.infsys.schedule.domain.RecurrenceType;
import com.infsys.students.application.StudentService;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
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
    private final RecurringRuleService recurringRuleService;
    private final PreparationService preparationService;
    private final CourseTemplateService templateService;
    private final MaterialService materialService;
    private final McpArguments arguments;
    private final List<McpToolDefinition> tools;
    private final List<McpToolDefinition> rawTools;
    private final List<McpToolDefinition.McpToolInfo> permissions;
    private final Map<String, McpToolDefinition> toolsByName;
    private final Map<String, McpToolDefinition> rawToolsByName;

    public McpToolCatalog(StudentService studentService,
                          StudentCourseService courseService,
                          LessonApplicationService lessonService,
                          SlotFinderService slotFinderService,
                          RecurringRuleService recurringRuleService,
                          PreparationService preparationService,
                          CourseTemplateService templateService,
                          MaterialService materialService,
                          ObjectMapper objectMapper,
                          Validator validator) {
        this.studentService = studentService;
        this.courseService = courseService;
        this.lessonService = lessonService;
        this.slotFinderService = slotFinderService;
        this.recurringRuleService = recurringRuleService;
        this.preparationService = preparationService;
        this.templateService = templateService;
        this.materialService = materialService;
        this.arguments = new McpArguments(objectMapper, validator);
        this.rawTools = buildPermissions();
        this.rawToolsByName = rawTools.stream()
                .collect(Collectors.toMap(McpToolDefinition::name, Function.identity(),
                        (first, second) -> first, LinkedHashMap::new));
        var grouped = McpGroupedTools.build(rawTools);
        this.tools = grouped.tools();
        this.permissions = grouped.permissions();
        this.toolsByName = tools.stream()
                .collect(Collectors.toMap(McpToolDefinition::name, Function.identity(),
                        (first, second) -> first, LinkedHashMap::new));
    }

    public List<McpToolDefinition> tools() {
        return tools;
    }

    public List<McpToolDefinition> rawTools() {
        return rawTools;
    }

    public Optional<McpToolDefinition> find(String name) {
        return Optional.ofNullable(toolsByName.get(name));
    }

    public Optional<McpToolDefinition> findRawTool(String name) {
        return Optional.ofNullable(rawToolsByName.get(name));
    }

    public List<String> permissionNames() {
        return permissions.stream().map(McpToolDefinition.McpToolInfo::name).toList();
    }

    public List<McpToolDefinition.McpToolInfo> catalog() {
        return permissions;
    }

    private List<McpToolDefinition> buildPermissions() {
        var tools = new java.util.ArrayList<>(List.of(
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
                                + "с учётом буфера и рабочего дня. Пауза в запросе не уменьшает обязательный буфер. "
                                + "Даты — ISO-8601 со смещением.",
                        McpToolGroup.READ,
                        schema(props(
                                "from", dateTime("Начало периода, ISO-8601 со смещением"),
                                "to", dateTime("Конец периода, ISO-8601 со смещением"),
                                "durationMinutes", integer("Нужная длительность занятия в минутах"),
                                "excludeLessonId", integer("ID переносимого занятия, которое не считается занятым"),
                                "bufferMinutes", boundedInteger("Пауза только для поиска, в минутах", 0, 1440)),
                                List.of("from", "to", "durationMinutes")),
                        (context, raw) -> {
                            var args = arguments.parse(raw, FreeSlotsArgs.class);
                            return slotFinderService.search(
                                    context.tutorId(),
                                    args.from().toInstant(),
                                    args.to().toInstant(),
                                    Duration.ofMinutes(args.durationMinutes()),
                                    args.excludeLessonId(), args.bufferMinutes());
                        }),
                new McpToolDefinition(
                        "list_recurring_rules", "Регулярные занятия",
                        "Показывает правила повторения, в том числе расписание и часовой пояс. Можно ограничить список учеником.",
                        McpToolGroup.READ, schema(props("studentId", integer("ID ученика (необязательно)")), List.of()),
                        (context, raw) -> {
                            var args = arguments.parse(raw, ListRecurringRulesArgs.class);
                            return Map.of("rules", recurringRuleService.listRules(context.tutorId(), args.studentId()));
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
                        McpToolGroup.DANGEROUS,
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
                        McpToolGroup.DANGEROUS,
                        schema(props(
                                "lessonId", integer("ID занятия"),
                                "version", integer("Текущая версия занятия")),
                                List.of("lessonId", "version")),
                        (context, raw) -> {
                            var args = arguments.parse(raw, LessonVersionArgs.class);
                            return lessonService.completeLesson(context.tutorId(), args.lessonId(), args.version());
                        }),
                new McpToolDefinition(
                        "assign_lesson_topics", "Назначить темы занятия",
                        "Заменяет весь список тем в указанном порядке. Возьми актуальную версию занятия из list_lessons, "
                                + "а lessonIds — это ID уроков курса того же ученика из get_student_curriculum. "
                                + "Пустой список снимает все незамороженные темы; пройденные темы должны остаться в списке.",
                        McpToolGroup.WRITE,
                        schema(props("lessonId", integer("ID занятия календаря"), "version", integer("Версия занятия"),
                                "lessonIds", props("type", "array", "items", boundedInteger("ID урока курса", 1, null),
                                        "maxItems", 10, "uniqueItems", true)), List.of("lessonId", "version", "lessonIds")),
                        (context, raw) -> {
                            var args = arguments.parse(raw, AssignLessonTopicsArgs.class);
                            return Map.of("topics", courseService.assignClassTopics(
                                    context.tutorId(), args.lessonId(), args.lessonIds(), args.version()));
                        }),
                new McpToolDefinition(
                        "create_recurring_rule", "Создать регулярное правило",
                        "Создаёт правило и ближайшие занятия; при пересечении вернётся SLOT_CONFLICT. Передавай часовой пояс "
                                + "расписания вместе с местным временем; даты — YYYY-MM-DD. По умолчанию повтор еженедельный.",
                        McpToolGroup.WRITE, recurringRuleSchema(), (context, raw) -> {
                            var spec = arguments.parse(raw, RecurringRuleArgs.class).toSpec();
                            return recurringRuleService.createRule(context.tutorId(), spec.studentId(),
                                    spec.recurrenceType(), spec.intervalValue(), spec.daysOfWeek(), spec.localTime(),
                                    spec.timezone(), spec.durationMinutes(), spec.startsOn(), spec.endsOn(), spec.courseId());
                        }),
                new McpToolDefinition(
                        "create_recurring_rules_batch", "Создать несколько регулярных правил",
                        "Создаёт несколько правил одной операцией (например, разные дни с разным временем). "
                                + "Если задан курс, темы распределяются по всем созданным занятиям хронологически.",
                        McpToolGroup.WRITE,
                        schema(props("rules", props("type", "array", "items", recurringRuleSchema(),
                                "minItems", 1, "maxItems", 20)), List.of("rules")), (context, raw) -> {
                            var args = arguments.parse(raw, BatchRecurringRulesArgs.class);
                            return recurringRuleService.createRulesBatch(context.tutorId(),
                                    args.rules().stream().map(RecurringRuleArgs::toSpec).toList());
                        }),
                new McpToolDefinition(
                        "extend_recurring_rule", "Продлить регулярное правило",
                        "Досоздаёт занятия в пределах горизонта и даты окончания правила, пропуская занятые даты.",
                        McpToolGroup.WRITE, ruleIdSchema(), (context, raw) -> {
                            var args = arguments.parse(raw, RecurringRuleIdArgs.class);
                            return Map.of("generatedCount", recurringRuleService.extendRule(context.tutorId(), args.ruleId()));
                        }),
                new McpToolDefinition(
                        "delete_recurring_rule", "Удалить регулярное правило",
                        "Удаляет правило. Передай cancelFuture явно: true отменяет будущие занятия, false сохраняет их.",
                        McpToolGroup.DANGEROUS, schema(props("ruleId", integer("ID правила"),
                                "cancelFuture", bool("Отменить будущие занятия")), List.of("ruleId", "cancelFuture")),
                        (context, raw) -> {
                            var args = arguments.parse(raw, DeleteRecurringRuleArgs.class);
                            recurringRuleService.deleteRule(context.tutorId(), args.ruleId(), args.cancelFuture());
                            return Map.of("ruleId", args.ruleId(), "deleted", true);
                        }),
                new McpToolDefinition(
                        "create_student", "Добавить ученика", "Создаёт карточку ученика, возвращает её ID.",
                        McpToolGroup.WRITE, schema(studentFields(), List.of("firstName")), (context, raw) -> {
                            var args = arguments.parse(raw, CreateStudentArgs.class);
                            return McpViews.StudentView.from(studentService.createStudent(context.tutorId(),
                                    args.firstName(), args.lastName(), args.notes()));
                        }),
                new McpToolDefinition(
                        "update_student", "Изменить карточку ученика",
                        "Заменяет имя, фамилию и заметки в карточке. Чтобы сохранить фамилию или заметки, передай "
                                + "их текущие значения из list_students; пропущенные необязательные поля очищаются.",
                        McpToolGroup.WRITE, schema(updateStudentFields(), List.of("studentId", "firstName")),
                        (context, raw) -> {
                            var args = arguments.parse(raw, UpdateStudentArgs.class);
                            return McpViews.StudentView.from(studentService.updateStudent(context.tutorId(),
                                    args.studentId(), args.firstName(), args.lastName(), args.notes()));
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
        ));
        tools.addAll(McpCurriculumTools.build(arguments, templateService, courseService));
        tools.addAll(McpMaterialTools.build(arguments, materialService, templateService, courseService));
        tools.addAll(McpStudentLinkTools.build(arguments, studentService));
        return List.copyOf(tools);
    }

    // ---------- JSON Schema ----------

    static Map<String, Object> schema(Map<String, Object> properties, List<String> required) {
        var result = new LinkedHashMap<String, Object>();
        result.put("type", "object");
        result.put("properties", properties);
        if (!required.isEmpty()) {
            result.put("required", required);
        }
        result.put("additionalProperties", false);
        return result;
    }

    static Map<String, Object> props(Object... pairs) {
        var result = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) {
            result.put((String) pairs[i], pairs[i + 1]);
        }
        return result;
    }

    static Map<String, Object> string(String description) {
        return props("type", "string", "description", description);
    }

    private static Map<String, Object> dateTime(String description) {
        return props("type", "string", "format", "date-time", "description", description);
    }

    static Map<String, Object> bool(String description) {
        return props("type", "boolean", "description", description);
    }

    static Map<String, Object> integer(String description) {
        return props("type", "integer", "description", description);
    }

    static Map<String, Object> boundedInteger(String description, int minimum, Integer maximum) {
        var result = integer(description);
        result.put("minimum", minimum);
        if (maximum != null) result.put("maximum", maximum);
        return result;
    }

    private static Map<String, Object> ruleIdSchema() {
        return schema(props("ruleId", integer("ID регулярного правила")), List.of("ruleId"));
    }

    private static Map<String, Object> recurringRuleSchema() {
        return schema(props(
                "studentId", integer("ID ученика"),
                "courseId", integer("ID курса ученика (необязательно)"),
                "recurrenceType", props("type", "string", "enum", List.of("WEEKLY", "INTERVAL_DAYS", "MONTHLY")),
                "intervalValue", boundedInteger("Каждые N недель, дней или месяцев в зависимости от типа", 1, 365),
                "daysOfWeek", props("type", "array", "description", "Для WEEKLY: 1 — понедельник, 7 — воскресенье",
                        "items", boundedInteger("День недели", 1, 7)),
                "localTime", string("Местное время HH:mm"),
                "timezone", string("IANA, например Europe/Moscow; по умолчанию пояс приложения"),
                "durationMinutes", boundedInteger("Длительность занятия в минутах", 5, 360),
                "startsOn", props("type", "string", "format", "date", "description", "Первый день правила"),
                "endsOn", props("type", "string", "format", "date", "description", "Последний день, если задан")),
                List.of("studentId", "localTime", "durationMinutes", "startsOn"));
    }

    private static Map<String, Object> studentFields() {
        return props("firstName", props("type", "string", "maxLength", 120),
                "lastName", props("type", "string", "maxLength", 120),
                "notes", props("type", "string", "maxLength", 2000));
    }

    private static Map<String, Object> updateStudentFields() {
        var fields = studentFields();
        fields.put("studentId", integer("ID ученика"));
        return fields;
    }

    // ---------- Входные аргументы ----------

    public record ListRecurringRulesArgs(@Positive Long studentId) {
    }

    public record RecurringRuleIdArgs(@NotNull @Positive Long ruleId) {
    }

    public record DeleteRecurringRuleArgs(@NotNull @Positive Long ruleId, @NotNull Boolean cancelFuture) {
    }

    public record AssignLessonTopicsArgs(@NotNull @Positive Long lessonId, @NotNull @PositiveOrZero Integer version,
                                         @NotNull @Size(max = 10) List<@NotNull @Positive Long> lessonIds) {
    }

    public record RecurringRuleArgs(@NotNull @Positive Long studentId, @Positive Long courseId,
                                    RecurrenceType recurrenceType, @Min(1) @Max(365) Integer intervalValue,
                                    List<@NotNull @Min(1) @Max(7) Short> daysOfWeek,
                                    @NotNull LocalTime localTime, String timezone,
                                    @NotNull @Min(5) @Max(360) Integer durationMinutes,
                                    @NotNull LocalDate startsOn, LocalDate endsOn) {
        RecurringRuleService.RuleSpec toSpec() {
            return new RecurringRuleService.RuleSpec(studentId, recurrenceType, intervalValue, daysOfWeek,
                    localTime, timezone, durationMinutes, startsOn, endsOn, courseId);
        }
    }

    public record BatchRecurringRulesArgs(@NotEmpty @Size(max = 20) List<@NotNull @Valid RecurringRuleArgs> rules) {
    }

    public record CreateStudentArgs(@NotBlank @Size(max = 120) String firstName,
                                    @Size(max = 120) String lastName, @Size(max = 2000) String notes) {
    }

    public record UpdateStudentArgs(@NotNull @Positive Long studentId, @NotBlank @Size(max = 120) String firstName,
                                    @Size(max = 120) String lastName, @Size(max = 2000) String notes) {
    }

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
            Long excludeLessonId,
            @Min(0) @Max(1440) Integer bufferMinutes) {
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
