package com.infsys.materials.persistence;

import jakarta.persistence.*;

import java.io.Serializable;
import java.util.Objects;

/** Материал урока шаблона (M:N, порядок по {@code position}). */
@Entity
@Table(name = "template_lesson_materials")
public class TemplateLessonMaterial {
    @EmbeddedId
    private Key id;
    @Column(nullable = false)
    private int position;

    protected TemplateLessonMaterial() {}

    public TemplateLessonMaterial(long templateLessonId, long materialId, int position) {
        this.id = new Key(templateLessonId, materialId);
        this.position = position;
    }

    public Key getId() { return id; }
    public int getPosition() { return position; }

    @Embeddable
    public static class Key implements Serializable {
        @Column(name = "template_lesson_id")
        private long templateLessonId;
        @Column(name = "material_id")
        private long materialId;

        protected Key() {}

        public Key(long templateLessonId, long materialId) {
            this.templateLessonId = templateLessonId;
            this.materialId = materialId;
        }

        public long getTemplateLessonId() { return templateLessonId; }
        public long getMaterialId() { return materialId; }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key key
                    && templateLessonId == key.templateLessonId
                    && materialId == key.materialId;
        }

        @Override
        public int hashCode() { return Objects.hash(templateLessonId, materialId); }
    }
}
