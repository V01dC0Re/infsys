package com.infsys.identity.application;

import com.infsys.common.application.ConflictException;
import com.infsys.common.application.UnauthorizedException;
import com.infsys.identity.persistence.RefreshSession;
import com.infsys.identity.persistence.RefreshSessionRepository;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.identity.persistence.UserAccountRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

@Service
public class AuthService {
    private static final int MIN_PASSWORD_LENGTH = 6;
    private static final int REFRESH_TOKEN_BYTES = 32;

    private final UserAccountRepository accounts;
    private final RefreshSessionRepository sessions;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;
    private final Duration refreshTtl;

    public AuthService(UserAccountRepository accounts,
                       RefreshSessionRepository sessions,
                       JwtService jwtService,
                       PasswordEncoder passwordEncoder,
                       @Value("${app.auth.refresh-ttl-days:30}") long refreshTtlDays) {
        this.accounts = accounts;
        this.sessions = sessions;
        this.jwtService = jwtService;
        this.passwordEncoder = passwordEncoder;
        this.refreshTtl = Duration.ofDays(Math.max(1, refreshTtlDays));
    }

    @Transactional
    public AuthResult register(String email, String password) {
        String normalizedEmail = normalizeEmail(email);
        String validatedPassword = validatePassword(password);
        if (accounts.findByEmail(normalizedEmail).isPresent()) {
            throw new ConflictException("EMAIL_EXISTS", "Аккаунт с таким email уже существует");
        }
        var account = accounts.saveAndFlush(new UserAccount(normalizedEmail, passwordEncoder.encode(validatedPassword)));
        return issueTokens(account, UUID.randomUUID());
    }

    @Transactional
    public AuthResult login(String email, String password) {
        if (email == null || email.isBlank() || password == null || password.isEmpty()) {
            throw new UnauthorizedException("Укажите email и пароль");
        }
        String normalizedEmail = normalizeEmail(email);
        var account = accounts.findByEmail(normalizedEmail)
                .orElseThrow(() -> new UnauthorizedException("Неверный email или пароль"));
        if (!passwordEncoder.matches(password, account.getPasswordHash())) {
            throw new UnauthorizedException("Неверный email или пароль");
        }
        return issueTokens(account, UUID.randomUUID());
    }

    @Transactional
    public AuthResult refresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new UnauthorizedException("Сессия не найдена");
        }
        String hash = TokenHashing.sha256Hex(rawRefreshToken);
        var session = sessions.findByTokenHash(hash)
                .orElseThrow(() -> new UnauthorizedException("Сессия недействительна"));
        if (session.isRevoked() || !session.getExpiresAt().isAfter(Instant.now())) {
            throw new UnauthorizedException("Сессия истекла, войдите снова");
        }
        session.revoke();
        sessions.save(session);

        var account = accounts.findById(session.getUserAccountId())
                .orElseThrow(() -> new UnauthorizedException("Учётная запись не найдена"));
        return issueTokens(account, session.getFamily());
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        sessions.findByTokenHash(TokenHashing.sha256Hex(rawRefreshToken))
                .ifPresent(session -> {
                    session.revoke();
                    sessions.save(session);
                });
    }

    @Transactional(readOnly = true)
    public TutorSummary currentUser(long tutorId) {
        var account = accounts.findById(tutorId)
                .orElseThrow(() -> new UnauthorizedException("Учётная запись не найдена"));
        return toSummary(account);
    }

    private AuthResult issueTokens(UserAccount account, UUID family) {
        String rawRefresh = TokenHashing.generateToken(REFRESH_TOKEN_BYTES);
        sessions.saveAndFlush(new RefreshSession(
                account.getId(),
                TokenHashing.sha256Hex(rawRefresh),
                family,
                Instant.now().plus(refreshTtl)));
        String accessToken = jwtService.createAccessToken(account.getId(), account.getEmail());
        return new AuthResult(
                accessToken,
                rawRefresh,
                jwtService.accessTtlSeconds(),
                refreshTtl.toSeconds(),
                toSummary(account));
    }

    private static String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Укажите email");
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private static String validatePassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException("Пароль должен содержать минимум " + MIN_PASSWORD_LENGTH + " символов");
        }
        return password;
    }

    private static TutorSummary toSummary(UserAccount account) {
        return new TutorSummary(account.getId(), account.getEmail(), account.getBufferMinutes());
    }

    public record TutorSummary(long id, String email, int bufferMinutes) {
    }

    public record AuthResult(
            String accessToken,
            String refreshToken,
            long accessMaxAgeSeconds,
            long refreshMaxAgeSeconds,
            TutorSummary user) {
    }
}
