package com.infsys.curriculum.application;

/**
 * Материал в ответе API: ссылка на файл библиотеки.
 * {@code inherited} — файл пришёл из шаблона, а не добавлен учеником.
 */
public record MaterialBriefView(
        long id,
        String originalName,
        String mimeType,
        long sizeBytes,
        boolean previewable,
        boolean inherited) {
}
