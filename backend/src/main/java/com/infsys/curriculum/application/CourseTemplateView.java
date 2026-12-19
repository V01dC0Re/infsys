package com.infsys.curriculum.application;

import java.util.List;

/** Шаблон курса: поля уровня шаблона, его материалы и уроки (включая архивные). */
public record CourseTemplateView(
        long id,
        String title,
        String description,
        List<MaterialBriefView> materials,
        List<TemplateLessonView> lessons) {

    public record TemplateLessonView(
            long id,
            int position,
            String title,
            String description,
            boolean archived,
            List<MaterialBriefView> materials) {
    }
}
