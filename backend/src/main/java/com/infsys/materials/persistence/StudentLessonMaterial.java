package com.infsys.materials.persistence;

import jakarta.persistence.*;

import java.io.Serializable;
import java.util.Objects;

/** Материалы урока ученика (StudentLessonMaterial, M:N). */
@Entity
@Table(name = "student_lesson_materials")
public class StudentLessonMaterial {
    @EmbeddedId
    private Key id;

    protected StudentLessonMaterial() {}

    public StudentLessonMaterial(long studentLessonId, long materialId) {
        this.id = new Key(studentLessonId, materialId);
    }

    public Key getId() { return id; }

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
