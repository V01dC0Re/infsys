package com.infsys.curriculum.application;

import com.infsys.curriculum.domain.TopicPriority;
import com.infsys.schedule.application.LessonSummaryQueryService.LessonBrief;

import java.util.List;

public record StudyPlanView(
        long id,
        long studentId,
        Long templateId,
        String title,
        List<PlanItemView> items) {

    public record PlanItemView(
            long id,
            long studyPlanId,
            Long sourceTopicId,
            int position,
            String title,
            String description,
            TopicPriority priority,
            boolean completed,
            Long lessonId,
            short lessonPosition,
            LessonBrief assignedLesson) {
    }

    public record StudentCurriculumView(
            long studentId,
            List<StudyPlanView> plans,
            List<LessonBrief> upcomingLessons) {
    }
}
