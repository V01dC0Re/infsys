package com.infsys.materials.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface TemplateCourseMaterialRepository
        extends JpaRepository<TemplateCourseMaterial, TemplateCourseMaterial.Key> {
    List<TemplateCourseMaterial> findByIdTemplateIdOrderByPosition(long templateId);
    List<TemplateCourseMaterial> findByIdTemplateIdIn(Collection<Long> templateIds);
    List<TemplateCourseMaterial> findByIdMaterialId(long materialId);
    void deleteByIdTemplateId(long templateId);
}
