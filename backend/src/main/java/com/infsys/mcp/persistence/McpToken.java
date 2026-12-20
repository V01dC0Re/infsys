package com.infsys.mcp.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Токен доступа к MCP-серверу. Открытое значение не хранится — только
 * SHA-256 хеш и короткий префикс для списка токенов на странице.
 */
@Entity
@Table(name = "mcp_tokens")
public class McpToken {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private long userAccountId;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String tokenHash;

    @Column(nullable = false)
    private String tokenPrefix;

    @Column(nullable = false)
    private String allowedTools = "";

    @Column(nullable = false)
    private boolean revoked;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    private Instant lastUsedAt;

    protected McpToken() {
    }

    public McpToken(long userAccountId, String name, String tokenHash, String tokenPrefix, Collection<String> allowedTools) {
        this.userAccountId = userAccountId;
        this.name = name;
        this.tokenHash = tokenHash;
        this.tokenPrefix = tokenPrefix;
        setAllowedTools(allowedTools);
    }

    public Long getId() { return id; }
    public long getUserAccountId() { return userAccountId; }
    public String getName() { return name; }
    public String getTokenHash() { return tokenHash; }
    public String getTokenPrefix() { return tokenPrefix; }
    public String getAllowedTools() { return allowedTools; }
    public boolean isRevoked() { return revoked; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getLastUsedAt() { return lastUsedAt; }

    public List<String> getAllowedToolsList() {
        if (allowedTools == null || allowedTools.isBlank()) {
            return List.of();
        }
        return Arrays.stream(allowedTools.split(","))
                .map(String::trim)
                .filter(name -> !name.isEmpty())
                .distinct()
                .toList();
    }

    public void setAllowedTools(Collection<String> tools) {
        this.allowedTools = tools.stream().distinct().collect(Collectors.joining(","));
    }

    public void rename(String name) {
        this.name = name;
    }

    public void setRevoked(boolean revoked) {
        this.revoked = revoked;
    }

    public void touchUsed(Instant moment) {
        this.lastUsedAt = moment;
    }
}
