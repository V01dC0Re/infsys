package com.infsys.curriculum.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface HiddenTemplateLessonRepository extends JpaRepository<HiddenTemplateLesson, HiddenTemplateLesson.Key> {
    List<HiddenTemplateLesson> findByIdCourseId(long courseId);
    boolean existsByIdCourseIdAndIdTemplateLessonId(long courseId, long templateLessonId);
    void deleteByIdCourseIdAndIdTemplateLessonId(long courseId, long templateLessonId);
}
