package com.infsys.curriculum.domain;

import com.infsys.curriculum.persistence.StudentLesson;
import com.infsys.curriculum.persistence.TemplateLesson;

/**
 * Каскад чтения контента урока ученика (§4.1):
 *
 * <ol>
 *   <li>урок пройден → снимок;</li>
 *   <li>поле переопределено у ученика → значение ученика;</li>
 *   <li>иначе → значение из шаблона;</li>
 *   <li>для своего урока (без ссылки) → только оверлей, недостающее — default.</li>
 * </ol>
 *
 * <p>Чтение без побочных эффектов: ни одна ветка ничего не записывает.
 * Переопределение присутствует, если колонка не {@code null}, поэтому
 * «переопределено пустым» отличимо от «не переопределено».
 */
public final class LessonContentResolver {
    public static final LessonContent EMPTY = new LessonContent("", null, null);

    private LessonContentResolver() {}

    public static LessonContent resolve(StudentLesson lesson, TemplateLesson template) {
        if (lesson.isDone()) {
            return new LessonContent(
                    nonNull(lesson.getSnapshotTitle(), EMPTY.title()),
                    lesson.getSnapshotDescription(),
                    lesson.getSnapshotDurationMinutes());
        }
        var templateContent = template != null
                ? new LessonContent(template.getTitle(), template.getDescription(), template.getDurationMinutes())
                : EMPTY;
        return new LessonContent(
                lesson.getOverrideTitle() != null ? lesson.getOverrideTitle() : templateContent.title(),
                lesson.getOverrideDescription() != null
                        ? lesson.getOverrideDescription() : templateContent.description(),
                lesson.getOverrideDurationMinutes() != null
                        ? lesson.getOverrideDurationMinutes() : templateContent.durationMinutes());
    }

    public static boolean isTitleOverridden(StudentLesson lesson) {
        return !lesson.isDone() && lesson.getOverrideTitle() != null;
    }

    public static boolean isDescriptionOverridden(StudentLesson lesson) {
        return !lesson.isDone() && lesson.getOverrideDescription() != null;
    }

    public static boolean isDurationOverridden(StudentLesson lesson) {
        return !lesson.isDone() && lesson.getOverrideDurationMinutes() != null;
    }

    /**
     * Бейдж «обновлено преподавателем» (§7): контент шаблона менялся после
     * того, как ученик последний раз видел урок. Момент «просмотра» ставится
     * при добавлении урока в курс и при явном открытии, поэтому бейдж не горит
     * у только что назначенных уроков.
     */
    public static boolean isUpdatedByTemplate(StudentLesson lesson, TemplateLesson template) {
        if (lesson.isDone() || template == null) {
            return false;
        }
        var viewedAt = lesson.getLastViewedAt();
        if (viewedAt == null) {
            return false;
        }
        return template.getContentUpdatedAt().isAfter(viewedAt);
    }

    private static String nonNull(String value, String fallback) {
        return value != null ? value : fallback;
    }
}
