package com.infsys.materials.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface StudentLessonMaterialSnapshotRepository
        extends JpaRepository<StudentLessonMaterialSnapshot, StudentLessonMaterialSnapshot.Key> {
    List<StudentLessonMaterialSnapshot> findByIdStudentLessonIdOrderByPosition(long studentLessonId);
    List<StudentLessonMaterialSnapshot> findByIdStudentLessonIdIn(Collection<Long> studentLessonIds);
    List<StudentLessonMaterialSnapshot> findByIdMaterialId(long materialId);
    void deleteByIdStudentLessonId(long studentLessonId);
}
