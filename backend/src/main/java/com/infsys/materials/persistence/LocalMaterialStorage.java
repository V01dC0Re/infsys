package com.infsys.materials.persistence;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.PathResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/**
 * Локальное хранилище бинарных файлов вне веб-ресурсов.
 */
@Component
public class LocalMaterialStorage {
    private final Path rootDir;
    private final Path tempDir;

    public LocalMaterialStorage(@Value("${app.materials.storage-dir:.data/materials}") String storageDir) {
        this.rootDir = Path.of(storageDir).toAbsolutePath().normalize();
        this.tempDir = this.rootDir.resolve(".tmp").normalize();
    }

    public Path stageTempFile(InputStream input) throws IOException {
        Files.createDirectories(tempDir);
        var tempFile = Files.createTempFile(tempDir, "upload-", ".part");
        try {
            Files.copy(input, tempFile, StandardCopyOption.REPLACE_EXISTING);
            return tempFile;
        } catch (IOException ex) {
            Files.deleteIfExists(tempFile);
            throw ex;
        }
    }

    public void moveToPermanent(Path tempFile, String storageKey) throws IOException {
        Files.createDirectories(rootDir);
        var target = resolveKey(storageKey);
        Files.move(tempFile, target, StandardCopyOption.REPLACE_EXISTING);
    }

    public Resource loadAsResource(String storageKey) {
        var path = resolveKey(storageKey);
        return new PathResource(path);
    }

    public void deleteIfExists(String storageKey) throws IOException {
        if (storageKey == null || storageKey.isBlank()) {
            return;
        }
        Files.deleteIfExists(resolveKey(storageKey));
    }

    public void deleteTempQuietly(Path tempFile) {
        if (tempFile == null) {
            return;
        }
        try {
            Files.deleteIfExists(tempFile);
        } catch (IOException ignored) {
            // временный файл будет подчинён при следующем запуске
        }
    }

    public void clearTempDirectory() throws IOException {
        if (!Files.isDirectory(tempDir)) {
            return;
        }
        try (var stream = Files.list(tempDir)) {
            for (var file : stream.toList()) {
                if (Files.isRegularFile(file)) {
                    Files.deleteIfExists(file);
                }
            }
        }
    }

    public String newStorageKey() {
        return UUID.randomUUID().toString();
    }

    private Path resolveKey(String storageKey) {
        var resolved = rootDir.resolve(storageKey).normalize();
        if (!resolved.startsWith(rootDir) || resolved.equals(rootDir) || resolved.startsWith(tempDir)) {
            throw new IllegalArgumentException("Недопустимый ключ хранения файла");
        }
        return resolved;
    }
}
