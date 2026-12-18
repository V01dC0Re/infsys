package com.infsys.materials.application;

import com.infsys.common.application.ConflictException;
import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.identity.application.TutorLock;
import com.infsys.materials.domain.MaterialStatus;
import com.infsys.materials.persistence.LessonMaterialRepository;
import com.infsys.materials.persistence.Material;
import com.infsys.materials.persistence.MaterialRepository;
import com.infsys.materials.persistence.StudentLessonMaterialRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Транзакционные операции над метаданными материалов и квотой.
 * Отделены от дискового ввода-вывода, чтобы не держать блокировку БД во время копирования файла.
 */
@Service
public class MaterialPersistenceTx {
    private final MaterialRepository materials;
    private final LessonMaterialRepository lessonMaterials;
    private final StudentLessonMaterialRepository studentLessonMaterials;
    private final TutorLock tutorLock;

    public MaterialPersistenceTx(MaterialRepository materials,
                                 LessonMaterialRepository lessonMaterials,
                                 StudentLessonMaterialRepository studentLessonMaterials,
                                 TutorLock tutorLock) {
        this.materials = materials;
        this.lessonMaterials = lessonMaterials;
        this.studentLessonMaterials = studentLessonMaterials;
        this.tutorLock = tutorLock;
    }

    @Transactional
    public Material reservePending(long tutorId,
                                   String originalName,
                                   String storageKey,
                                   String mimeType,
                                   long sizeBytes,
                                   long quotaBytes) {
        tutorLock.lock(tutorId);
        long used = materials.sumSizeBytesByOwnerId(tutorId);
        if (used + sizeBytes > quotaBytes) {
            long limitMb = Math.max(1, quotaBytes / (1024 * 1024));
            throw new ConflictException(
                    "QUOTA_EXCEEDED",
                    "Превышена квота дискового пространства (" + limitMb + " МБ). Освободите место или расширьте тариф.");
        }
        var entity = new Material(tutorId, originalName, storageKey, mimeType, sizeBytes);
        return materials.saveAndFlush(entity);
    }

    @Transactional
    public Material markReady(long materialId) {
        var material = materials.findById(materialId)
                .orElseThrow(() -> new ResourceNotFoundException("Материал не найден: " + materialId));
        material.setStatus(MaterialStatus.READY);
        return materials.saveAndFlush(material);
    }

    @Transactional
    public void rollbackPending(long materialId) {
        materials.findById(materialId).ifPresent(material -> {
            if (material.getStatus() == MaterialStatus.PENDING) {
                materials.delete(material);
            }
        });
    }

    @Transactional
    public String markDeleting(long tutorId, long materialId) {
        tutorLock.lock(tutorId);
        var material = materials.findByIdAndOwnerId(materialId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Материал не найден: " + materialId));
        if (material.getStatus() == MaterialStatus.PENDING) {
            throw new ConflictException("UPLOAD_IN_PROGRESS", "Файл ещё загружается");
        }
        material.setStatus(MaterialStatus.DELETING);
        materials.saveAndFlush(material);
        return material.getStorageKey();
    }

    @Transactional
    public void finalizeDeletion(long materialId) {
        lessonMaterials.deleteByIdMaterialId(materialId);
        studentLessonMaterials.deleteByIdMaterialId(materialId);
        materials.deleteById(materialId);
    }

    @Transactional(readOnly = true)
    public List<Material> findIncompleteMaterials() {
        return materials.findByStatusIn(List.of(MaterialStatus.PENDING, MaterialStatus.DELETING));
    }
}
