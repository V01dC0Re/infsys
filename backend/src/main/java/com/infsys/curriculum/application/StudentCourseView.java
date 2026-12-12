package com.infsys.curriculum.application;

import com.infsys.curriculum.domain.LessonContent;
import com.infsys.curriculum.domain.TopicPriority;
import com.infsys.schedule.application.LessonSummaryQueryService.LessonBrief;

import java.time.Instant;
import java.util.List;

/**
 * Курс ученика глазами API: итоговый (уже разрешённый) контент плюс признаки
 * «переопределено», «пройдено», «обновлено преподавателем», «удалён из шаблона».
 */
public record StudentCourseView(
        long id,
        long studentId,
        Long templateId,
        String title,
        String description,
        boolean titleOverridden,
        boolean descriptionOverridden,
        List<StudentLessonView> lessons,
        List<TemplateLessonView> newTemplateLessons) {

    public record StudentLessonView(
            long id,
            long courseId,
            Long templateLessonId,
            int position,
            String title,
            String description,
            Integer durationMinutes,
            boolean titleOverridden,
            boolean descriptionOverridden,
            boolean durationOverridden,
            boolean completed,
            boolean updatedByTemplate,
            boolean removedFromTemplate,
            TopicPriority priority,
            Instant lastViewedAt,
            Long lessonId,
            short lessonPosition,
            LessonBrief assignedLesson) {
    }

    /** Урок шаблона, который можно добавить в курс (§4.9). */
    public record TemplateLessonView(long id, int position, String title, String description, Integer durationMinutes) {
    }

    public record StudentCurriculumView(
            long studentId,
            List<StudentCourseView> courses,
            List<LessonBrief> upcomingLessons) {
    }

    static LessonContent content(String title, String description, Integer durationMinutes) {
        return new LessonContent(title, description, durationMinutes);
    }
}
