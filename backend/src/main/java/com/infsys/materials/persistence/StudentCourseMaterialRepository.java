package com.infsys.materials.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StudentCourseMaterialRepository
        extends JpaRepository<StudentCourseMaterial, StudentCourseMaterial.Key> {
    List<StudentCourseMaterial> findByIdCourseIdOrderByPosition(long courseId);
    List<StudentCourseMaterial> findByIdMaterialId(long materialId);
    void deleteByIdCourseId(long courseId);
}
