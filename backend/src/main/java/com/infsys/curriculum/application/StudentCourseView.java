package com.infsys.curriculum.application;

import com.infsys.schedule.application.LessonSummaryQueryService.LessonBrief;

import java.util.List;

/**
 * Курс ученика глазами API: итоговый (уже разрешённый) контент плюс признаки
 * «переопределено», «пройдено», «удалён из шаблона».
 */
public record StudentCourseView(
        long id,
        long studentId,
        Long templateId,
        String title,
        String description,
        boolean titleOverridden,
        boolean descriptionOverridden,
        boolean materialsOverridden,
        List<MaterialBriefView> materials,
        List<StudentLessonView> lessons,
        List<TemplateLessonView> newTemplateLessons) {

    public record StudentLessonView(
            long id,
            long courseId,
            Long templateLessonId,
            int position,
            String title,
            String description,
            boolean titleOverridden,
            boolean descriptionOverridden,
            boolean completed,
            boolean removedFromTemplate,
            List<MaterialBriefView> materials,
            List<MaterialBriefView> hiddenMaterials,
            Long lessonId,
            short lessonPosition,
            LessonBrief assignedLesson) {
    }

    /** Урок шаблона, который можно добавить в курс (§4.9). */
    public record TemplateLessonView(long id, int position, String title, String description) {
    }

    public record StudentCurriculumView(
            long studentId,
            List<StudentCourseView> courses,
            List<LessonBrief> upcomingLessons) {
    }
}
