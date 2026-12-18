package com.infsys.materials.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface LessonMaterialRepository extends JpaRepository<LessonMaterial, LessonMaterial.Key> {
    List<LessonMaterial> findByIdLessonId(long lessonId);
    void deleteByIdLessonId(long lessonId);
    void deleteByIdMaterialId(long materialId);
}
