package com.infsys.materials.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface StudentLessonMaterialRepository
        extends JpaRepository<StudentLessonMaterial, StudentLessonMaterial.Key> {
    List<StudentLessonMaterial> findByIdStudentLessonIdOrderByPosition(long studentLessonId);
    List<StudentLessonMaterial> findByIdStudentLessonIdIn(Collection<Long> studentLessonIds);
    List<StudentLessonMaterial> findByIdMaterialId(long materialId);
    void deleteByIdMaterialId(long materialId);
    void deleteByIdStudentLessonId(long studentLessonId);
}
