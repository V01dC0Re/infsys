package com.infsys.materials.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PlanItemMaterialRepository extends JpaRepository<PlanItemMaterial, PlanItemMaterial.Key> {
    List<PlanItemMaterial> findByIdPlanItemId(long planItemId);
}