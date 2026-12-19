package com.infsys.materials.persistence;

import jakarta.persistence.*;

import java.io.Serializable;
import java.util.Objects;

/**
 * Материал курса ученика (M:N). Строки существуют только когда у курса
 * включено переопределение ({@code student_courses.override_materials}).
 */
@Entity
@Table(name = "student_course_materials")
public class StudentCourseMaterial {
    @EmbeddedId
    private Key id;
    @Column(nullable = false)
    private int position;

    protected StudentCourseMaterial() {}

    public StudentCourseMaterial(long courseId, long materialId, int position) {
        this.id = new Key(courseId, materialId);
        this.position = position;
    }

    public Key getId() { return id; }
    public int getPosition() { return position; }

    @Embeddable
    public static class Key implements Serializable {
        @Column(name = "course_id")
        private long courseId;
        @Column(name = "material_id")
        private long materialId;

        protected Key() {}

        public Key(long courseId, long materialId) {
            this.courseId = courseId;
            this.materialId = materialId;
        }

        public long getCourseId() { return courseId; }
        public long getMaterialId() { return materialId; }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key key && courseId == key.courseId && materialId == key.materialId;
        }

        @Override
        public int hashCode() { return Objects.hash(courseId, materialId); }
    }
}
