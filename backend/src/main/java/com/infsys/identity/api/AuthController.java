package com.infsys.identity.api;

import com.infsys.identity.application.AuthService;
import com.infsys.identity.application.TutorContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    public static final String ACCESS_COOKIE = "infsys_access";
    public static final String REFRESH_COOKIE = "infsys_refresh";

    private final AuthService authService;
    private final TutorContext tutorContext;
    private final boolean cookieSecure;

    public AuthController(AuthService authService,
                          TutorContext tutorContext,
                          @Value("${app.auth.cookie-secure:false}") boolean cookieSecure) {
        this.authService = authService;
        this.tutorContext = tutorContext;
        this.cookieSecure = cookieSecure;
    }

    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(@Valid @RequestBody AuthRequest request) {
        var result = authService.register(request.email(), request.password());
        return withAuthCookies(HttpStatus.CREATED, result);
    }

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        var result = authService.login(request.email(), request.password());
        return withAuthCookies(HttpStatus.OK, result);
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
        var result = authService.refresh(refreshToken);
        return withAuthCookies(HttpStatus.OK, result);
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @CookieValue(name = REFRESH_COOKIE, required = false) String refreshToken) {
        authService.logout(refreshToken);
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, clearCookie(ACCESS_COOKIE, "/api").toString())
                .header(HttpHeaders.SET_COOKIE, clearCookie(REFRESH_COOKIE, "/api/v1/auth").toString())
                .build();
    }

    @GetMapping("/me")
    public AuthService.TutorSummary me() {
        return authService.currentUser(tutorContext.tutorId());
    }

    private ResponseEntity<AuthResponse> withAuthCookies(HttpStatus status, AuthService.AuthResult result) {
        ResponseCookie accessCookie = ResponseCookie.from(ACCESS_COOKIE, result.accessToken())
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite("Lax")
                .path("/api")
                .maxAge(result.accessMaxAgeSeconds())
                .build();
        ResponseCookie refreshCookie = ResponseCookie.from(REFRESH_COOKIE, result.refreshToken())
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite("Lax")
                .path("/api/v1/auth")
                .maxAge(result.refreshMaxAgeSeconds())
                .build();
        return ResponseEntity.status(status)
                .header(HttpHeaders.SET_COOKIE, accessCookie.toString())
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                .body(new AuthResponse(result.accessToken(), result.user()));
    }

    private ResponseCookie clearCookie(String name, String path) {
        return ResponseCookie.from(name, "")
                .httpOnly(true)
                .secure(cookieSecure)
                .sameSite("Lax")
                .path(path)
                .maxAge(0)
                .build();
    }

    public record AuthRequest(
            @NotBlank(message = "Укажите email")
            @Email(message = "Некорректный формат email")
            @Size(max = 200, message = "Email не длиннее 200 символов")
            String email,
            @NotBlank(message = "Укажите пароль")
            @Size(min = 6, max = 128, message = "Пароль должен быть от 6 до 128 символов")
            String password) {
    }

    public record LoginRequest(
            @NotBlank(message = "Укажите email")
            @Email(message = "Некорректный формат email")
            String email,
            @NotBlank(message = "Укажите пароль")
            String password) {
    }

    public record AuthResponse(String accessToken, AuthService.TutorSummary user) {
    }
}
