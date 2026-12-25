package com.infsys.mcp.application;

import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.mcp.persistence.McpToken;
import com.infsys.mcp.persistence.McpTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
public class McpTokenService {
    private static final String TOKEN_PREFIX = "mcp_";
    private static final int RANDOM_BYTES = 32;
    private static final int DISPLAY_PREFIX_LENGTH = 12;
    private static final int MAX_NAME_LENGTH = 120;

    private final McpTokenRepository tokens;
    private final McpToolCatalog catalog;
    private final SecureRandom random = new SecureRandom();

    public McpTokenService(McpTokenRepository tokens, McpToolCatalog catalog) {
        this.tokens = tokens;
        this.catalog = catalog;
    }

    @Transactional(readOnly = true)
    public List<McpTokenView> listTokens(long tutorId) {
        return tokens.findByUserAccountIdOrderByCreatedAtDescIdDesc(tutorId).stream()
                .map(McpTokenService::toView)
                .toList();
    }

    @Transactional
    public CreatedMcpToken createToken(long tutorId, String requestedName, List<String> requestedTools) {
        var name = normalizeName(requestedName);
        var allowedTools = normalizeTools(requestedTools);
        var rawToken = generateRawToken();
        var token = new McpToken(tutorId, name, hash(rawToken), displayPrefix(rawToken), allowedTools);
        var saved = tokens.saveAndFlush(token);
        return new CreatedMcpToken(rawToken, toView(saved));
    }

    @Transactional
    public McpTokenView updateToken(long tutorId,
                                    long tokenId,
                                    String requestedName,
                                    List<String> requestedTools,
                                    Boolean revoked) {
        var token = requireOwned(tutorId, tokenId);
        if (requestedName != null) {
            token.rename(normalizeName(requestedName));
        }
        if (requestedTools != null) {
            token.setAllowedTools(normalizeTools(requestedTools));
        }
        if (revoked != null) {
            token.setRevoked(revoked);
        }
        return toView(tokens.saveAndFlush(token));
    }

    @Transactional
    public void deleteToken(long tutorId, long tokenId) {
        tokens.delete(requireOwned(tutorId, tokenId));
    }

    /**
     * Проверяет предъявленный токен и возвращает контекст преподавателя.
     * Отозванный, удалённый или неизвестный токен — {@link Optional#empty()}.
     */
    @Transactional
    public Optional<McpToolContext> authenticate(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        return tokens.findByTokenHashAndRevokedFalse(hash(rawToken))
                .map(token -> {
                    token.touchUsed(Instant.now());
                    return new McpToolContext(
                            token.getUserAccountId(),
                            token.getId(),
                            Set.copyOf(token.getAllowedToolsList()));
                });
    }

    private McpToken requireOwned(long tutorId, long tokenId) {
        return tokens.findByIdAndUserAccountId(tokenId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Токен не найден: " + tokenId));
    }

    private String normalizeName(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Укажите название токена");
        }
        var normalized = name.trim();
        if (normalized.length() > MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("Название токена не длиннее 120 символов");
        }
        return normalized;
    }

    private List<String> normalizeTools(List<String> requestedTools) {
        var requested = requestedTools == null ? List.<String>of() : requestedTools;
        var known = catalog.permissionNames();
        var unknown = requested.stream()
                .filter(name -> !known.contains(name))
                .distinct()
                .toList();
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException("Неизвестные инструменты: " + String.join(", ", unknown));
        }
        var selected = new LinkedHashSet<>(requested);
        return known.stream().filter(selected::contains).toList();
    }

    private String generateRawToken() {
        var bytes = new byte[RANDOM_BYTES];
        random.nextBytes(bytes);
        return TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String displayPrefix(String rawToken) {
        return rawToken.substring(0, Math.min(DISPLAY_PREFIX_LENGTH, rawToken.length()));
    }

    static String hash(String rawToken) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(rawToken.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 недоступен", exception);
        }
    }

    private static McpTokenView toView(McpToken token) {
        return new McpTokenView(
                token.getId(),
                token.getName(),
                token.getTokenPrefix(),
                token.getAllowedToolsList(),
                token.isRevoked(),
                token.getCreatedAt(),
                token.getLastUsedAt());
    }

    public record McpTokenView(
            long id,
            String name,
            String tokenPrefix,
            List<String> allowedTools,
            boolean revoked,
            Instant createdAt,
            Instant lastUsedAt) {
    }

    public record CreatedMcpToken(String token, McpTokenView view) {
    }
}
