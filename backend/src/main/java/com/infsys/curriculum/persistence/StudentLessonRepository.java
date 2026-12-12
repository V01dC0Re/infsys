package com.infsys.curriculum.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StudentLessonRepository extends JpaRepository<StudentLesson, Long> {
    List<StudentLesson> findByCourseIdOrderByPosition(long courseId);
    List<StudentLesson> findByCourseIdInOrderByCourseIdAscPositionAsc(Collection<Long> courseIds);
    Optional<StudentLesson> findByIdAndCourseId(long id, long courseId);
    List<StudentLesson> findByLessonIdOrderByLessonPosition(long lessonId);
    List<StudentLesson> findByLessonIdInOrderByLessonIdAscLessonPositionAsc(Collection<Long> lessonIds);
    List<StudentLesson> findByCourseIdAndTemplateLessonId(long courseId, long templateLessonId);
    List<StudentLesson> findByTemplateLessonIdIn(Collection<Long> templateLessonIds);
}
