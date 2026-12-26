package com.infsys.mcp.application;

import com.infsys.curriculum.application.CourseTemplateService;
import com.infsys.curriculum.application.StudentCourseService;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

import static com.infsys.mcp.application.McpToolCatalog.*;

/** Редактирование учебных планов через те же сервисы, что и REST. */
final class McpCurriculumTools {
    private McpCurriculumTools() {
    }

    static List<McpToolDefinition> build(McpArguments arguments, CourseTemplateService templates,
                                         StudentCourseService courses) {
        return List.of(
                write(arguments, "create_template", "Создать шаблон курса",
                        "Создаёт шаблон с названием и необязательным описанием.",
                        schema(props("title", sizedString("Название", 200),
                                "description", sizedString("Описание", 2000)),
                                List.of("title")), Content.class,
                        (tutor, a) -> templates.createTemplate(tutor, a.title(), a.description())),
                write(arguments, "update_template", "Изменить шаблон курса",
                        "Заменяет название и описание; пропущенное описание очищается.",
                        schema(props("templateId", boundedInteger("ID шаблона", 1, null),
                                "title", sizedString("Название", 200),
                                "description", sizedString("Описание", 2000)),
                                List.of("templateId", "title")), TemplateContent.class,
                        (tutor, a) -> templates.updateTemplate(tutor, a.templateId(), a.title(), a.description())),
                dangerous(arguments, "delete_template", "Удалить шаблон курса",
                        "Удаляет шаблон. Сервис сохраняет содержимое связанных курсов учеников.",
                        schema(props("templateId", boundedInteger("ID шаблона", 1, null),
                                "confirm", confirmation()),
                                List.of("templateId", "confirm")), DeleteTemplate.class,
                        (tutor, a) -> { templates.deleteTemplate(tutor, a.templateId()); return Map.of("deleted", true); }),
                write(arguments, "add_template_lesson", "Добавить урок в шаблон",
                        "Добавляет урок в конец шаблона.",
                        schema(props("templateId", boundedInteger("ID шаблона", 1, null),
                                "title", sizedString("Название", 200),
                                "description", sizedString("Описание", 2000)),
                                List.of("templateId", "title")), TemplateContent.class,
                        (tutor, a) -> templates.addLesson(tutor, a.templateId(), a.title(), a.description())),
                write(arguments, "update_template_lesson", "Изменить урок шаблона",
                        "Заменяет название и описание урока; пропущенное описание очищается.",
                        schema(props("templateId", boundedInteger("ID шаблона", 1, null),
                                "lessonId", boundedInteger("ID урока внутри шаблона или курса", 1, null),
                                "title", sizedString("Название", 200),
                                "description", sizedString("Описание", 2000)),
                                List.of("templateId", "lessonId", "title")), TemplateLessonContent.class,
                        (tutor, a) -> templates.updateLesson(tutor, a.templateId(), a.lessonId(), a.title(), a.description())),
                dangerous(arguments, "archive_template_lesson", "Архивировать урок шаблона",
                        "Архивирует урок, не удаляя его у учеников.",
                        schema(props("templateId", boundedInteger("ID шаблона", 1, null),
                                "lessonId", boundedInteger("ID урока внутри шаблона или курса", 1, null)),
                                List.of("templateId", "lessonId")), TemplateLesson.class,
                        (tutor, a) -> templates.archiveLesson(tutor, a.templateId(), a.lessonId())),
                write(arguments, "restore_template_lesson", "Восстановить урок шаблона",
                        "Снимает архивный статус.",
                        schema(props("templateId", boundedInteger("ID шаблона", 1, null),
                                "lessonId", boundedInteger("ID урока внутри шаблона или курса", 1, null)),
                                List.of("templateId", "lessonId")), TemplateLesson.class,
                        (tutor, a) -> templates.restoreLesson(tutor, a.templateId(), a.lessonId())),
                write(arguments, "reorder_template_lessons", "Изменить порядок уроков шаблона",
                        "Передай весь порядок из get_template, включая архивные уроки.",
                        schema(props("templateId", boundedInteger("ID шаблона", 1, null),
                                "lessonIds", idArray("Полный список ID уроков в новом порядке")),
                                List.of("templateId", "lessonIds")), TemplateOrder.class,
                        (tutor, a) -> templates.reorderLessons(tutor, a.templateId(), a.lessonIds())),
                write(arguments, "create_student_course", "Добавить курс ученику",
                        "Копирует структуру указанного шаблона. Для своего курса без templateId укажи title.",
                        schema(props("studentId", boundedInteger("ID ученика", 1, null),
                                "templateId", boundedInteger("ID шаблона", 1, null),
                                "title", sizedString("Название", 200)),
                                List.of("studentId")), CreateCourse.class,
                        (tutor, a) -> courses.createCourse(tutor, a.studentId(), a.templateId(), a.title())),
                write(arguments, "update_student_course", "Изменить курс ученика",
                        "Меняет только переданные поля. Пустое описание переопределяет наследуемое описание пустым.",
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null),
                                "title", sizedString("Название", 200),
                                "description", sizedString("Описание", 2000)),
                                List.of("courseId")), CourseContent.class,
                        (tutor, a) -> courses.updateCourseContent(tutor, a.courseId(), a.title(), a.description())),
                dangerous(arguments, "reset_student_course", "Сбросить правки курса ученика",
                        "Сбрасывает переопределения названия, описания и набора материалов курса к шаблону.",
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null)),
                                List.of("courseId")), Course.class,
                        (tutor, a) -> courses.resetCourseContent(tutor, a.courseId())),
                dangerous(arguments, "delete_student_course", "Удалить курс ученика",
                        "Удаляет курс ученика; шаблон не меняется.",
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null),
                                "confirm", confirmation()),
                                List.of("courseId", "confirm")), DeleteCourse.class,
                        (tutor, a) -> { courses.deleteCourse(tutor, a.courseId()); return Map.of("deleted", true); }),
                write(arguments, "add_course_lesson", "Добавить свой урок",
                        "Добавляет собственный урок в курс ученика, не меняя шаблон.",
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null),
                                "title", sizedString("Название", 200),
                                "description", sizedString("Описание", 2000)),
                                List.of("courseId", "title")), OwnLesson.class,
                        (tutor, a) -> courses.addOwnLesson(tutor, a.courseId(), a.title(), a.description())),
                write(arguments, "update_course_lesson", "Изменить урок курса",
                        "Меняет только переданные поля, не меняя шаблон. Пройденный урок защищён от правок.",
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null),
                                "lessonId", boundedInteger("ID урока внутри шаблона или курса", 1, null),
                                "title", sizedString("Название", 200),
                                "description", sizedString("Описание", 2000)),
                                List.of("courseId", "lessonId")), CourseLessonContent.class,
                        (tutor, a) -> courses.updateLessonContent(tutor, a.courseId(), a.lessonId(), a.title(), a.description())),
                dangerous(arguments, "reset_course_lesson", "Сбросить правки урока курса",
                        "Возвращает наследуемый контент связанного с шаблоном урока.",
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null),
                                "lessonId", boundedInteger("ID урока внутри шаблона или курса", 1, null)),
                                List.of("courseId", "lessonId")), CourseLesson.class,
                        (tutor, a) -> courses.resetLessonContent(tutor, a.courseId(), a.lessonId())),
                dangerous(arguments, "delete_course_lesson", "Удалить урок курса",
                        "Удаляет свой урок или скрывает связанный. Пройденный удаляется только при отдельном confirmCompleted=true.",
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null),
                                "lessonId", boundedInteger("ID урока внутри шаблона или курса", 1, null),
                                "confirm", confirmation(),
                                "confirmCompleted", bool("Отдельное подтверждение удаления пройденного урока")),
                                List.of("courseId", "lessonId", "confirm")), DeleteLesson.class,
                        (tutor, a) -> courses.deleteLesson(tutor, a.courseId(), a.lessonId(), Boolean.TRUE.equals(a.confirmCompleted()))),
                write(arguments, "reorder_course_lessons", "Изменить порядок уроков курса",
                        "Передай полный порядок из get_student_curriculum, включая скрытые в интерфейсе позиции.",
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null),
                                "lessonIds", idArray("Полный список ID уроков в новом порядке")),
                                List.of("courseId", "lessonIds")), CourseOrder.class,
                        (tutor, a) -> courses.reorderLessons(tutor, a.courseId(), a.lessonIds())),
                dangerous(arguments, "complete_course_lesson", "Отметить урок курса пройденным",
                        "Фиксирует снимок контента урока курса. Не то же самое, что завершение занятия в календаре.",
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null),
                                "lessonId", boundedInteger("ID урока внутри шаблона или курса", 1, null)),
                                List.of("courseId", "lessonId")), CourseLesson.class,
                        (tutor, a) -> courses.completeLesson(tutor, a.courseId(), a.lessonId())),
                dangerous(arguments, "detach_course_lesson", "Отвязать урок от шаблона",
                        "Сохраняет текущий контент как собственный, шаблон больше не влияет на этот урок.",
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null),
                                "lessonId", boundedInteger("ID урока внутри шаблона или курса", 1, null)),
                                List.of("courseId", "lessonId")), CourseLesson.class,
                        (tutor, a) -> courses.detachLesson(tutor, a.courseId(), a.lessonId())),
                write(arguments, "add_template_lessons_to_course", "Вставить уроки из шаблона",
                        "Добавляет ещё не скопированные уроки из родительского шаблона. Без beforeLessonId вставляет в конец.",
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null),
                                "templateLessonIds", idArray("ID уроков родительского шаблона"),
                                "beforeLessonId", boundedInteger("ID урока курса, перед которым вставить", 1, null)),
                                List.of("courseId", "templateLessonIds")), AddTemplateLessons.class,
                        (tutor, a) -> courses.addTemplateLessons(tutor, a.courseId(), a.templateLessonIds(), a.beforeLessonId())),
                write(arguments, "sync_course_order", "Согласовать порядок курса с расписанием",
                        "Перестраивает порядок непройденных уроков курса по датам занятий.",
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null)),
                                List.of("courseId")), Course.class,
                        (tutor, a) -> courses.rebalanceCourseOrder(tutor, a.courseId())),
                write(arguments, "distribute_course", "Распределить темы курса",
                        "Назначает темы на предстоящие занятия ученика; rebalance=true пересобирает текущие назначения курса.",
                        schema(props("courseId", boundedInteger("ID курса ученика", 1, null),
                                "rebalance", bool("Пересобрать назначения курса")),
                                List.of("courseId")), Distribute.class,
                        (tutor, a) -> courses.distributeCourseToUpcoming(tutor, a.courseId(), Boolean.TRUE.equals(a.rebalance())))
        );
    }

    private static <T> McpToolDefinition write(McpArguments arguments, String name, String title, String description,
                                               Map<String, Object> schema, Class<T> type, BiFunction<Long, T, Object> call) {
        return tool(arguments, name, title, description, McpToolGroup.WRITE, schema, type, call);
    }

    private static <T> McpToolDefinition dangerous(McpArguments arguments, String name, String title, String description,
                                                   Map<String, Object> schema, Class<T> type, BiFunction<Long, T, Object> call) {
        return tool(arguments, name, title, description, McpToolGroup.DANGEROUS, schema, type, call);
    }

    private static <T> McpToolDefinition tool(McpArguments arguments, String name, String title, String description,
                                              McpToolGroup group, Map<String, Object> schema, Class<T> type,
                                              BiFunction<Long, T, Object> call) {
        return new McpToolDefinition(name, title, description, group, schema,
                (context, raw) -> call.apply(context.tutorId(), arguments.parse(raw, type)));
    }

    private static Map<String, Object> sizedString(String description, int maximum) {
        return props("type", "string", "description", description, "maxLength", maximum);
    }

    private static Map<String, Object> idArray(String description) {
        return props("type", "array", "description", description, "uniqueItems", true,
                "items", boundedInteger("ID урока", 1, null));
    }

    private static Map<String, Object> confirmation() {
        return props("type", "boolean", "const", true, "description", "Явно подтвердить удаление");
    }

    private record Content(@NotBlank @Size(max = 200) String title,
            @Size(max = 2000) String description) {
    }

    private record TemplateContent(@NotNull @Positive Long templateId,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 2000) String description) {
    }

    private record DeleteTemplate(@NotNull @Positive Long templateId,
            @NotNull @AssertTrue Boolean confirm) {
    }

    private record TemplateLessonContent(@NotNull @Positive Long templateId,
            @NotNull @Positive Long lessonId,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 2000) String description) {
    }

    private record TemplateLesson(@NotNull @Positive Long templateId,
            @NotNull @Positive Long lessonId) {
    }

    private record TemplateOrder(@NotNull @Positive Long templateId,
            @NotNull List<@NotNull @Positive Long> lessonIds) {
    }

    private record CreateCourse(@NotNull @Positive Long studentId,
            @Positive Long templateId,
            @Size(max = 200) String title) {
    }

    private record CourseContent(@NotNull @Positive Long courseId,
            @Size(max = 200) String title,
            @Size(max = 2000) String description) {
    }

    private record Course(@NotNull @Positive Long courseId) {
    }

    private record DeleteCourse(@NotNull @Positive Long courseId,
            @NotNull @AssertTrue Boolean confirm) {
    }

    private record OwnLesson(@NotNull @Positive Long courseId,
            @NotBlank @Size(max = 200) String title,
            @Size(max = 2000) String description) {
    }

    private record CourseLessonContent(@NotNull @Positive Long courseId,
            @NotNull @Positive Long lessonId,
            @Size(max = 200) String title,
            @Size(max = 2000) String description) {
    }

    private record CourseLesson(@NotNull @Positive Long courseId,
            @NotNull @Positive Long lessonId) {
    }

    private record DeleteLesson(@NotNull @Positive Long courseId,
            @NotNull @Positive Long lessonId,
            @NotNull @AssertTrue Boolean confirm,
            Boolean confirmCompleted) {
    }

    private record CourseOrder(@NotNull @Positive Long courseId,
            @NotNull List<@NotNull @Positive Long> lessonIds) {
    }

    private record AddTemplateLessons(@NotNull @Positive Long courseId,
            @NotNull List<@NotNull @Positive Long> templateLessonIds,
            @Positive Long beforeLessonId) {
    }

    private record Distribute(@NotNull @Positive Long courseId,
            Boolean rebalance) {
    }
}
