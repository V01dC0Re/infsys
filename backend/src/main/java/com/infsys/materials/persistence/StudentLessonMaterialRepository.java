package com.infsys.materials.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StudentLessonMaterialRepository
        extends JpaRepository<StudentLessonMaterial, StudentLessonMaterial.Key> {
    List<StudentLessonMaterial> findByIdStudentLessonId(long studentLessonId);
}
