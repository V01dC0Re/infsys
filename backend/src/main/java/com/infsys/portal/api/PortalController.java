package com.infsys.portal.api;

import com.infsys.portal.application.StudentPortalService;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Instant;

@RestController
@RequestMapping("/api/v1/portal/{shareToken}")
public class PortalController {
    private final StudentPortalService portalService;

    public PortalController(StudentPortalService portalService) {
        this.portalService = portalService;
    }

    @GetMapping
    public ResponseEntity<StudentPortalService.PortalView> get(
            @PathVariable String shareToken,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(portalService.getPortal(shareToken, from, to));
    }

    @GetMapping("/materials/{materialId}/file")
    public ResponseEntity<Resource> downloadMaterial(
            @PathVariable String shareToken,
            @PathVariable long materialId,
            @RequestParam(defaultValue = "false") boolean download) {
        var payload = portalService.loadMaterialForPortal(shareToken, materialId, download);
        var disposition = ContentDisposition.builder(payload.inline() ? "inline" : "attachment")
                .filename(payload.originalName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(payload.contentType()))
                .contentLength(payload.sizeBytes())
                .body(payload.resource());
    }
}
