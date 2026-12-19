package com.infsys.materials.api;

import com.infsys.identity.application.TutorContext;
import com.infsys.materials.application.MaterialService;
import com.infsys.materials.application.MaterialView;
import com.infsys.materials.domain.MaterialStatus;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class MaterialController {
    private final MaterialService service;
    private final TutorContext tutorContext;

    public MaterialController(MaterialService service, TutorContext tutorContext) {
        this.service = service;
        this.tutorContext = tutorContext;
    }

    @GetMapping("/materials")
    public MaterialLibraryResponse list() {
        var library = service.listLibrary(tutorContext.tutorId());
        return new MaterialLibraryResponse(
                library.usedBytes(),
                library.quotaBytes(),
                library.materials().stream().map(MaterialController::toDto).toList());
    }

    @PostMapping(value = "/materials", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<MaterialDto> upload(
            @RequestParam("file") MultipartFile file) throws IOException {
        var created = service.upload(
                tutorContext.tutorId(),
                file.getOriginalFilename(),
                file.getContentType(),
                file.getSize(),
                file.getInputStream());
        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(created));
    }

    @GetMapping("/materials/{id}/file")
    public ResponseEntity<Resource> download(
            @PathVariable long id,
            @RequestParam(defaultValue = "false") boolean download) {
        var payload = service.loadForDownload(tutorContext.tutorId(), id, download);
        var disposition = ContentDisposition.builder(payload.inline() ? "inline" : "attachment")
                .filename(payload.originalName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(payload.contentType()))
                .contentLength(payload.sizeBytes())
                .body(payload.resource());
    }

    @DeleteMapping("/materials/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        service.deleteMaterial(tutorContext.tutorId(), id);
    }

    private static MaterialDto toDto(MaterialView view) {
        return new MaterialDto(
                view.id(),
                view.originalName(),
                view.mimeType(),
                view.sizeBytes(),
                view.status(),
                view.createdAt(),
                view.previewable());
    }

    public record MaterialLibraryResponse(long usedBytes, long quotaBytes, List<MaterialDto> materials) {
    }

    public record MaterialDto(
            long id,
            String originalName,
            String mimeType,
            long sizeBytes,
            MaterialStatus status,
            Instant createdAt,
            boolean previewable) {
    }
}
