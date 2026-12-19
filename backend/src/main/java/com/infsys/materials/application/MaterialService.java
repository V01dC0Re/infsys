package com.infsys.materials.application;

import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.materials.application.MaterialView.MaterialLibraryView;
import com.infsys.materials.domain.MaterialStatus;
import com.infsys.materials.persistence.LocalMaterialStorage;
import com.infsys.materials.persistence.Material;
import com.infsys.materials.persistence.MaterialRepository;
import com.infsys.materials.persistence.StudentLessonMaterial;
import com.infsys.materials.persistence.StudentLessonMaterialRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

@Service
public class MaterialService {
    private static final long MAX_FILE_BYTES = 50L * 1024 * 1024;
    private final MaterialRepository materials;
    private final MaterialPersistenceTx persistenceTx;
    private final LocalMaterialStorage storage;
    private final long quotaBytes;

    public MaterialService(MaterialRepository materials,
                           MaterialPersistenceTx persistenceTx,
                           LocalMaterialStorage storage,
                           @Value("${app.materials.quota-bytes:1073741824}") long quotaBytes) {
        this.materials = materials;
        this.persistenceTx = persistenceTx;
        this.storage = storage;
        this.quotaBytes = quotaBytes;
    }

    @Transactional(readOnly = true)
    public MaterialLibraryView listLibrary(long tutorId) {
        long used = materials.sumSizeBytesByOwnerId(tutorId);
        var items = materials.findByOwnerIdAndStatusOrderByCreatedAtDescIdDesc(tutorId, MaterialStatus.READY)
                .stream()
                .map(MaterialService::toView)
                .toList();
        return new MaterialLibraryView(used, quotaBytes, items);
    }

    public MaterialView upload(long tutorId,
                               String rawFilename,
                               String rawContentType,
                               long declaredSize,
                               InputStream contentStream) {
        if (declaredSize <= 0) {
            throw new IllegalArgumentException("Файл не должен быть пустым");
        }
        if (declaredSize > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("Максимальный размер файла — 50 МБ");
        }
        var sanitizedName = sanitizeFilename(rawFilename);
        var mimeType = normalizeMimeType(sanitizedName, rawContentType);

        Path tempFile = null;
        Material reserved = null;
        try {
            tempFile = storage.stageTempFile(contentStream);
            long actualSize = Files.size(tempFile);
            if (actualSize <= 0) {
                throw new IllegalArgumentException("Файл не должен быть пустым");
            }
            if (actualSize > MAX_FILE_BYTES) {
                throw new IllegalArgumentException("Максимальный размер файла — 50 МБ");
            }

            var storageKey = storage.newStorageKey();
            reserved = persistenceTx.reservePending(
                    tutorId, sanitizedName, storageKey, mimeType, actualSize, quotaBytes);

            storage.moveToPermanent(tempFile, storageKey);
            tempFile = null;
            var ready = persistenceTx.markReady(reserved.getId());
            return toView(ready);
        } catch (IOException ex) {
            cleanupFailedUpload(reserved, tempFile);
            throw new IllegalStateException("Не удалось сохранить файл в хранилище", ex);
        } catch (RuntimeException ex) {
            cleanupFailedUpload(reserved, tempFile);
            throw ex;
        }
    }

    public DownloadPayload loadForDownload(long tutorId, long materialId, boolean forceDownload) {
        var material = materials.findByIdAndOwnerIdAndStatus(materialId, tutorId, MaterialStatus.READY)
                .orElseThrow(() -> new ResourceNotFoundException("Материал не найден: " + materialId));
        var resource = storage.loadAsResource(material.getStorageKey());
        if (!resource.exists()) {
            throw new ResourceNotFoundException("Файл материала отсутствует в хранилище");
        }
        boolean previewable = !forceDownload && isPreviewable(material.getMimeType());
        String responseMime = previewable ? material.getMimeType() : "application/octet-stream";
        return new DownloadPayload(material.getOriginalName(), responseMime, previewable, material.getSizeBytes(), resource);
    }

    public void deleteMaterial(long tutorId, long materialId) {
        var storageKey = persistenceTx.markDeleting(tutorId, materialId);
        try {
            storage.deleteIfExists(storageKey);
        } catch (IOException ex) {
            throw new IllegalStateException("Не удалось удалить файл материала с диска", ex);
        }
        persistenceTx.finalizeDeletion(materialId);
    }

    private void cleanupFailedUpload(Material reserved, Path tempFile) {
        storage.deleteTempQuietly(tempFile);
        if (reserved != null) {
            try {
                storage.deleteIfExists(reserved.getStorageKey());
            } catch (IOException ignored) {
                // будет подхвачено при следующем запуске
            }
            persistenceTx.rollbackPending(reserved.getId());
        }
    }

    private void requireReadyOwned(long tutorId, long materialId) {
        materials.findByIdAndOwnerIdAndStatus(materialId, tutorId, MaterialStatus.READY)
                .orElseThrow(() -> new ResourceNotFoundException("Материал не найден: " + materialId));
    }

    private void requireOwnedAnyStatus(long tutorId, long materialId) {
        materials.findByIdAndOwnerId(materialId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Материал не найден: " + materialId));
    }

    private static boolean isPreviewable(String mimeType) {
        return MaterialPreview.isPreviewable(mimeType);
    }

    private static String sanitizeFilename(String raw) {
        if (raw == null || raw.isBlank()) {
            return "file";
        }
        var nameOnly = raw.replace('\\', '/');
        int slash = nameOnly.lastIndexOf('/');
        if (slash >= 0) {
            nameOnly = nameOnly.substring(slash + 1);
        }
        var trimmed = nameOnly.trim();
        return trimmed.isEmpty() ? "file" : trimmed;
    }

    private static String normalizeMimeType(String filename, String rawContentType) {
        var lowerName = filename.toLowerCase(Locale.ROOT);
        var mime = rawContentType == null ? "" : rawContentType.trim().toLowerCase(Locale.ROOT);
        int semicolon = mime.indexOf(';');
        if (semicolon > 0) {
            mime = mime.substring(0, semicolon).trim();
        }
        if ("image/jpg".equals(mime)) {
            mime = "image/jpeg";
        }
        if (mime.isEmpty() || "application/octet-stream".equals(mime)) {
            if (lowerName.endsWith(".pdf")) return "application/pdf";
            if (lowerName.endsWith(".png")) return "image/png";
            if (lowerName.endsWith(".jpg") || lowerName.endsWith(".jpeg")) return "image/jpeg";
            if (lowerName.endsWith(".md")) return "text/markdown";
            if (lowerName.endsWith(".txt")) return "text/plain";
            return "application/octet-stream";
        }
        return mime;
    }

    private static MaterialView toView(Material material) {
        return new MaterialView(
                material.getId(),
                material.getOriginalName(),
                material.getMimeType(),
                material.getSizeBytes(),
                material.getStatus(),
                material.getCreatedAt(),
                isPreviewable(material.getMimeType()));
    }

    public record DownloadPayload(
            String originalName,
            String contentType,
            boolean inline,
            long sizeBytes,
            Resource resource) {
    }
}
