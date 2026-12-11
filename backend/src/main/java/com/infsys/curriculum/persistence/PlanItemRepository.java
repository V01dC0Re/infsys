package com.infsys.curriculum.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PlanItemRepository extends JpaRepository<PlanItem, Long> {
    List<PlanItem> findByStudyPlanIdOrderByPosition(long studyPlanId);
    List<PlanItem> findByStudyPlanIdInOrderByStudyPlanIdAscPositionAsc(Collection<Long> studyPlanIds);
    Optional<PlanItem> findByIdAndStudyPlanId(long id, long studyPlanId);
    List<PlanItem> findByLessonIdOrderByLessonPosition(long lessonId);
    List<PlanItem> findByLessonIdInOrderByLessonIdAscLessonPositionAsc(Collection<Long> lessonIds);
}
