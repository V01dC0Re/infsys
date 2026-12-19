package com.infsys.materials.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface TemplateLessonMaterialRepository
        extends JpaRepository<TemplateLessonMaterial, TemplateLessonMaterial.Key> {
    List<TemplateLessonMaterial> findByIdTemplateLessonIdOrderByPosition(long templateLessonId);
    List<TemplateLessonMaterial> findByIdTemplateLessonIdIn(Collection<Long> templateLessonIds);
    List<TemplateLessonMaterial> findByIdMaterialId(long materialId);
    void deleteByIdTemplateLessonId(long templateLessonId);
}
