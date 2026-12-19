package com.infsys.materials.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface StudentLessonHiddenMaterialRepository
        extends JpaRepository<StudentLessonHiddenMaterial, StudentLessonHiddenMaterial.Key> {
    List<StudentLessonHiddenMaterial> findByIdStudentLessonId(long studentLessonId);
    List<StudentLessonHiddenMaterial> findByIdStudentLessonIdIn(Collection<Long> studentLessonIds);
    List<StudentLessonHiddenMaterial> findByIdMaterialId(long materialId);
}
