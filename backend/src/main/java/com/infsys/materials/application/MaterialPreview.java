package com.infsys.materials.application;

import java.util.Set;

/** Какие типы файлов можно показать в предпросмотре прямо в браузере. */
public final class MaterialPreview {
    private static final Set<String> PREVIEWABLE_MIMES = Set.of(
            "application/pdf",
            "image/jpeg",
            "image/png",
            "text/plain",
            "text/markdown");

    private MaterialPreview() {}

    public static boolean isPreviewable(String mimeType) {
        return mimeType != null && PREVIEWABLE_MIMES.contains(mimeType.toLowerCase());
    }
}
