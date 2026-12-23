package com.infsys.portal.api;

import com.infsys.portal.application.StudentPortalService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

@RestController
@RequestMapping("/api/v1/portal")
public class PortalController {
    public static final String PORTAL_COOKIE = "infsys_portal";
    public static final String PORTAL_HEADER = "X-Portal-Token";
    private static final long PORTAL_COOKIE_MAX_AGE = Duration.ofDays(180).toSeconds();

    private final StudentPortalService portalService;
    private final boolean cookieSecure;

    public PortalController(StudentPortalService portalService,
                            @Value("${app.auth.cookie-secure:false}") boolean cookieSecure) {
        this.portalService = portalService;
        this.cookieSecure = cookieSecure;
    }

    @PostMapping("/attach")
    public ResponseEntity<StudentPortalService.PortalView> attach(
            @Valid @RequestBody AttachRequest request,
            @RequestHeader(name = PORTAL_HEADER, required = false) String headerToken,
            @CookieValue(name = PORTAL_COOKIE, required = false) String cookieToken,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        String existingToken = firstNonBlank(request.portalToken(), headerToken, cookieToken);
        var view = portalService.attachByTokenOrUrl(
                existingToken, request.tokenOrUrl(), Boolean.TRUE.equals(request.strictMerge()), from, to);
        var cookie = ResponseCookie.from(PORTAL_COOKIE, view.portalToken())
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite("Lax")
                .path("/api/v1/portal")
                .maxAge(PORTAL_COOKIE_MAX_AGE)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(view);
    }

    @GetMapping
    public StudentPortalService.PortalView get(
            @RequestParam(name = "portalToken", required = false) String queryToken,
            @RequestHeader(name = PORTAL_HEADER, required = false) String headerToken,
            @CookieValue(name = PORTAL_COOKIE, required = false) String cookieToken,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        String effectiveToken = firstNonBlank(queryToken, headerToken, cookieToken);
        return portalService.getPortal(effectiveToken, from, to);
    }

    @DeleteMapping("/profiles/{studentId}")
    public StudentPortalService.PortalView detachProfile(
            @PathVariable long studentId,
            @RequestParam(name = "portalToken", required = false) String queryToken,
            @RequestHeader(name = PORTAL_HEADER, required = false) String headerToken,
            @CookieValue(name = PORTAL_COOKIE, required = false) String cookieToken,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        String effectiveToken = firstNonBlank(queryToken, headerToken, cookieToken);
        return portalService.detachProfile(effectiveToken, studentId, from, to);
    }

    @GetMapping("/materials/{materialId}/file")
    public ResponseEntity<Resource> downloadMaterial(
            @PathVariable long materialId,
            @RequestParam(defaultValue = "false") boolean download,
            @RequestParam(name = "portalToken", required = false) String queryToken,
            @RequestHeader(name = PORTAL_HEADER, required = false) String headerToken,
            @CookieValue(name = PORTAL_COOKIE, required = false) String cookieToken) {
        String effectiveToken = firstNonBlank(queryToken, headerToken, cookieToken);
        var payload = portalService.loadMaterialForPortal(effectiveToken, materialId, download);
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

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    public record AttachRequest(
            @NotBlank(message = "Вставьте ссылку или код от репетитора")
            String tokenOrUrl,
            String portalToken,
            Boolean strictMerge) {
    }
}
