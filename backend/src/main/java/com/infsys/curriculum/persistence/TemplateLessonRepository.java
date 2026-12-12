package com.infsys.curriculum.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TemplateLessonRepository extends JpaRepository<TemplateLesson, Long> {
    List<TemplateLesson> findByTemplateIdOrderByPosition(long templateId);
    List<TemplateLesson> findByTemplateIdInOrderByTemplateIdAscPositionAsc(Collection<Long> templateIds);
    List<TemplateLesson> findByTemplateIdAndArchivedFalseOrderByPosition(long templateId);
    Optional<TemplateLesson> findByIdAndTemplateId(long id, long templateId);
    long countByTemplateIdAndArchivedFalse(long templateId);
}
