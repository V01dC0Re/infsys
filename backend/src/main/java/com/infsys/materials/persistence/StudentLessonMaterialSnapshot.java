package com.infsys.materials.persistence;

import jakarta.persistence.*;

import java.io.Serializable;
import java.util.Objects;

/**
 * Снимок материалов пройденного урока: итоговый список на момент прохождения.
 * После прохождения наследование не читается, поэтому правки шаблона
 * не меняют историю.
 */
@Entity
@Table(name = "student_lesson_material_snapshot")
public class StudentLessonMaterialSnapshot {
    @EmbeddedId
    private Key id;
    @Column(nullable = false)
    private int position;
    @Column(nullable = false)
    private boolean inherited;

    protected StudentLessonMaterialSnapshot() {}

    public StudentLessonMaterialSnapshot(long studentLessonId, long materialId, int position, boolean inherited) {
        this.id = new Key(studentLessonId, materialId);
        this.position = position;
        this.inherited = inherited;
    }

    public Key getId() { return id; }
    public int getPosition() { return position; }
    public boolean isInherited() { return inherited; }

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
            return other instanceof Key key
                    && studentLessonId == key.studentLessonId
                    && materialId == key.materialId;
        }

        @Override
        public int hashCode() { return Objects.hash(studentLessonId, materialId); }
    }
}
