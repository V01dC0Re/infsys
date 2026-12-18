package com.infsys.materials.persistence;

import com.infsys.materials.domain.MaterialStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface MaterialRepository extends JpaRepository<Material, Long> {
    Optional<Material> findByIdAndOwnerId(long id, long ownerId);
    Optional<Material> findByIdAndOwnerIdAndStatus(long id, long ownerId, MaterialStatus status);
    List<Material> findByOwnerIdAndStatusOrderByCreatedAtDescIdDesc(long ownerId, MaterialStatus status);
    List<Material> findByOwnerIdAndIdIn(long ownerId, Collection<Long> ids);
    List<Material> findByStatusIn(Collection<MaterialStatus> statuses);

    @Query("select coalesce(sum(material.sizeBytes), 0) from Material material where material.ownerId = :ownerId")
    long sumSizeBytesByOwnerId(@Param("ownerId") long ownerId);
}
