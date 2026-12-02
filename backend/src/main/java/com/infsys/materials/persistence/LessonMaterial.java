package com.infsys.materials.persistence;

import jakarta.persistence.*;

import java.io.Serializable;
import java.util.Objects;

@Entity
@Table(name = "lesson_materials")
public class LessonMaterial {
    @EmbeddedId
    private Key id;

    protected LessonMaterial() {}

    public LessonMaterial(long lessonId, long materialId) {
        this.id = new Key(lessonId, materialId);
    }

    public Key getId() { return id; }

    @Embeddable
    public static class Key implements Serializable {
        private long lessonId;
        private long materialId;

        protected Key() {}

        public Key(long lessonId, long materialId) {
            this.lessonId = lessonId;
            this.materialId = materialId;
        }

        public long getLessonId() { return lessonId; }
        public long getMaterialId() { return materialId; }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key key && lessonId == key.lessonId && materialId == key.materialId;
        }

        @Override
        public int hashCode() { return Objects.hash(lessonId, materialId); }
    }
}