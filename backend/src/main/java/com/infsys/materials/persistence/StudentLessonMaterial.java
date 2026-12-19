package com.infsys.materials.persistence;

import jakarta.persistence.*;

import java.io.Serializable;
import java.util.Objects;

/**
 * Свои материалы урока ученика (StudentLessonMaterial, M:N): файлы, которые
 * добавлены поверх унаследованных из шаблона.
 */
@Entity
@Table(name = "student_lesson_materials")
public class StudentLessonMaterial {
    @EmbeddedId
    private Key id;
    @Column(nullable = false)
    private int position;

    protected StudentLessonMaterial() {}

    public StudentLessonMaterial(long studentLessonId, long materialId, int position) {
        this.id = new Key(studentLessonId, materialId);
        this.position = position;
    }

    public Key getId() { return id; }
    public int getPosition() { return position; }

    @Embeddable
    public static class Key implements Serializable {
        @Column(name = "student_lesson_id")
        private long studentLessonId;
        @Column(name = "material_id")
        private long materialId;

        protected Key() {}

        public Key(long studentLessonId, long materialId) {
            this.studentLessonId = studentLessonId;
            this.materialId = materialId;
        }

        public long getStudentLessonId() { return studentLessonId; }
        public long getMaterialId() { return materialId; }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key key && studentLessonId == key.studentLessonId && materialId == key.materialId;
        }

        @Override
        public int hashCode() { return Objects.hash(studentLessonId, materialId); }
    }
}
