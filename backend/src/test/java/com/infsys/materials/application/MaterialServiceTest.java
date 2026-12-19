package com.infsys.materials.application;

import com.infsys.common.application.ConflictException;
import com.infsys.identity.application.TutorLock;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.materials.domain.MaterialStatus;
import com.infsys.materials.persistence.LocalMaterialStorage;
import com.infsys.materials.persistence.Material;
import com.infsys.materials.persistence.MaterialRepository;
import com.infsys.materials.persistence.StudentLessonMaterialRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MaterialServiceTest {
    private static final long TUTOR_ID = 1L;
    private static final long QUOTA_BYTES = 100L;

    @TempDir Path tempDir;

    @Mock private MaterialRepository materials;
    @Mock private StudentLessonMaterialRepository studentLessonMaterials;
    @Mock private TutorLock tutorLock;

    private LocalMaterialStorage storage;
    private MaterialService service;

    @BeforeEach
    void setUp() {
        storage = new LocalMaterialStorage(tempDir.toString());
        var persistenceTx = new MaterialPersistenceTx(materials, studentLessonMaterials, tutorLock);
        service = new MaterialService(materials, persistenceTx, storage, QUOTA_BYTES);
    }

    @Test
    void uploadsFileEnforcesQuotaAndServesSafeDownloadHeaders() throws Exception {
        byte[] content = "hello pdf".getBytes(StandardCharsets.UTF_8);
        when(tutorLock.lock(TUTOR_ID)).thenReturn(new UserAccount("t@e.t", "h"));
        when(materials.sumSizeBytesByOwnerId(TUTOR_ID)).thenReturn(0L);
        var stored = new Material[1];
        when(materials.saveAndFlush(any(Material.class))).thenAnswer(inv -> {
            Material m = inv.getArgument(0);
            if (m.getId() == null) {
                ReflectionTestUtils.setField(m, "id", 10L);
            }
            stored[0] = m;
            return m;
        });
        when(materials.findById(10L)).thenAnswer(inv -> Optional.ofNullable(stored[0]));

        var uploaded = service.upload(TUTOR_ID, "../notes.pdf", "application/octet-stream",
                content.length, new ByteArrayInputStream(content));
        assertThat(uploaded.originalName()).isEqualTo("notes.pdf");
        assertThat(uploaded.mimeType()).isEqualTo("application/pdf");
        assertThat(uploaded.previewable()).isTrue();
        assertThat(uploaded.status()).isEqualTo(MaterialStatus.READY);

        // Проверяем квоту на следующий файл
        when(materials.sumSizeBytesByOwnerId(TUTOR_ID)).thenReturn(95L);
        byte[] extra = "1234567890".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> service.upload(TUTOR_ID, "big.txt", "text/plain",
                extra.length, new ByteArrayInputStream(extra)))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("QUOTA_EXCEEDED");

        // Временных файлов после ошибки не остаётся
        try (var tmpFiles = Files.list(tempDir.resolve(".tmp"))) {
            assertThat(tmpFiles.toList()).isEmpty();
        }

        // Небезопасный HTML отдаётся строго как attachment (application/octet-stream)
        var htmlMaterial = new Material(TUTOR_ID, "page.html", "html-key", "text/html", 5);
        htmlMaterial.setStatus(MaterialStatus.READY);
        ReflectionTestUtils.setField(htmlMaterial, "id", 11L);
        storage.moveToPermanent(storage.stageTempFile(new ByteArrayInputStream("<b/>".getBytes())), "html-key");
        when(materials.findByIdAndOwnerIdAndStatus(11L, TUTOR_ID, MaterialStatus.READY))
                .thenReturn(Optional.of(htmlMaterial));

        var payload = service.loadForDownload(TUTOR_ID, 11L, false);
        assertThat(payload.inline()).isFalse();
        assertThat(payload.contentType()).isEqualTo("application/octet-stream");
    }

}
