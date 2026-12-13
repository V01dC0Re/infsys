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
    public static final LessonContent EMPTY = new LessonContent("", null);

    private LessonContentResolver() {}

    public static LessonContent resolve(StudentLesson lesson, TemplateLesson template) {
        if (lesson.isDone()) {
            return new LessonContent(
                    nonNull(lesson.getSnapshotTitle(), EMPTY.title()),
                    lesson.getSnapshotDescription());
        }
        var templateContent = template != null
                ? new LessonContent(template.getTitle(), template.getDescription())
                : EMPTY;
        return new LessonContent(
                lesson.getOverrideTitle() != null ? lesson.getOverrideTitle() : templateContent.title(),
                lesson.getOverrideDescription() != null
                        ? lesson.getOverrideDescription() : templateContent.description());
    }

    public static boolean isTitleOverridden(StudentLesson lesson) {
        return !lesson.isDone() && lesson.getOverrideTitle() != null;
    }

    public static boolean isDescriptionOverridden(StudentLesson lesson) {
        return !lesson.isDone() && lesson.getOverrideDescription() != null;
    }

    private static String nonNull(String value, String fallback) {
        return value != null ? value : fallback;
    }
}
