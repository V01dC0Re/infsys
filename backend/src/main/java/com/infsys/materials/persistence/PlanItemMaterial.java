package com.infsys.materials.persistence;

import jakarta.persistence.*;

import java.io.Serializable;
import java.util.Objects;

@Entity
@Table(name = "plan_item_materials")
public class PlanItemMaterial {
    @EmbeddedId
    private Key id;

    protected PlanItemMaterial() {}

    public PlanItemMaterial(long planItemId, long materialId) {
        this.id = new Key(planItemId, materialId);
    }

    public Key getId() { return id; }

    @Embeddable
    public static class Key implements Serializable {
        private long planItemId;
        private long materialId;

        protected Key() {}

        public Key(long planItemId, long materialId) {
            this.planItemId = planItemId;
            this.materialId = materialId;
        }

        public long getPlanItemId() { return planItemId; }
        public long getMaterialId() { return materialId; }

        @Override
        public boolean equals(Object other) {
            return other instanceof Key key && planItemId == key.planItemId && materialId == key.materialId;
        }

        @Override
        public int hashCode() { return Objects.hash(planItemId, materialId); }
    }
}