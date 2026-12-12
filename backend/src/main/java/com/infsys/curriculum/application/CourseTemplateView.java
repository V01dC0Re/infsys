package com.infsys.curriculum.application;

import java.time.Instant;
import java.util.List;

/** Шаблон курса: поля уровня шаблона и его уроки, включая архивные. */
public record CourseTemplateView(
        long id,
        String title,
        String description,
        List<TemplateLessonView> lessons) {

    public record TemplateLessonView(
            long id,
            int position,
            String title,
            String description,
            Integer durationMinutes,
            boolean archived,
            Instant contentUpdatedAt) {
    }
}
