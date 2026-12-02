package com.infsys.curriculum.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PlanItemRepository extends JpaRepository<PlanItem, Long> {
    List<PlanItem> findByStudyPlanIdOrderByPosition(long studyPlanId);
    List<PlanItem> findByLessonIdOrderByLessonPosition(long lessonId);
}