package com.infsys.materials.persistence;

import jakarta.persistence.*;

import java.io.Serializable;
import java.util.Objects;

/** Материал курса-шаблона (M:N, порядок по {@code position}). */
@Entity
@Table(name = "template_course_materials")
public class TemplateCourseMaterial {
    @EmbeddedId
    private Key id;
    @Column(nullable = false)
    private int position;

    protected TemplateCourseMaterial() {}

    public TemplateCourseMaterial(long templateId, long materialId, int position) {
        this.id = new Key(templateId, materialId);
        this.position = position;
    }

    public Key getId() { return id; }
    public int getPosition() { return position; }

    @Embeddable
    public static class Key implements Serializable {
        @Column(name = "template_id")
        private long templateId;
        @Column(name = "material_id")
        private long materialId;

        protected Key() {}

        public Key(long templateId, long materialId) {
            this.templateId = templateId;
            this.materialId = materialId;
        }

        public long getTemplateId() { return templateId; }
        public long getMaterialId() { return materialId; }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key key && templateId == key.templateId && materialId == key.materialId;
        }

        @Override
        public int hashCode() { return Objects.hash(templateId, materialId); }
    }
}
