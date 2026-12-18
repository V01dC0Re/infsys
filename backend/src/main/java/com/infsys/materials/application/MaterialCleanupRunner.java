package com.infsys.materials.application;

import com.infsys.materials.domain.MaterialStatus;
import com.infsys.materials.persistence.LocalMaterialStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Очищает незавершённые загрузки (PENDING) и доудаляет файлы со статусом DELETING после сбоя.
 */
@Component
public class MaterialCleanupRunner {
    private static final Logger log = LoggerFactory.getLogger(MaterialCleanupRunner.class);

    private final MaterialPersistenceTx persistenceTx;
    private final LocalMaterialStorage storage;

    public MaterialCleanupRunner(MaterialPersistenceTx persistenceTx, LocalMaterialStorage storage) {
        this.persistenceTx = persistenceTx;
        this.storage = storage;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void cleanupOnStartup() {
        try {
            storage.clearTempDirectory();
        } catch (IOException ex) {
            log.warn("Не удалось очистить временный каталог загрузок: {}", ex.getMessage());
        }

        for (var material : persistenceTx.findIncompleteMaterials()) {
            try {
                storage.deleteIfExists(material.getStorageKey());
                if (material.getStatus() == MaterialStatus.PENDING) {
                    persistenceTx.rollbackPending(material.getId());
                } else if (material.getStatus() == MaterialStatus.DELETING) {
                    persistenceTx.finalizeDeletion(material.getId());
                }
            } catch (Exception ex) {
                log.warn("Не удалось завершить очистку материала {}: {}", material.getId(), ex.getMessage());
            }
        }
    }
}
