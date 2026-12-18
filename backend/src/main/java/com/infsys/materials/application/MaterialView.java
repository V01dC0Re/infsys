package com.infsys.materials.application;

import com.infsys.materials.domain.MaterialStatus;

import java.time.Instant;
import java.util.List;

public record MaterialView(
        long id,
        String originalName,
        String mimeType,
        long sizeBytes,
        MaterialStatus status,
        Instant createdAt,
        boolean previewable) {

    public record MaterialLibraryView(
            long usedBytes,
            long quotaBytes,
            List<MaterialView> materials) {
    }

    public record WorkspaceMaterialView(
            long id,
            String originalName,
            String mimeType,
            long sizeBytes,
            boolean previewable,
            List<String> sources) {
    }
}
