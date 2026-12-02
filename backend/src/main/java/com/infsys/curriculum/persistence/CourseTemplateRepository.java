package com.infsys.curriculum.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CourseTemplateRepository extends JpaRepository<CourseTemplate, Long> {
    Optional<CourseTemplate> findByIdAndTutorId(long id, long tutorId);
    List<CourseTemplate> findByTutorIdOrderByTitleAscIdAsc(long tutorId);
}