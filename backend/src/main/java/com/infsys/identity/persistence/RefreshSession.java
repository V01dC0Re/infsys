package com.infsys.identity.persistence;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * Задел под JWT-аутентификацию: аутентификации в приложении нет
 * (см. AGENTS.md), поэтому сущность используется только в
 * {@code PersistenceTest}. Удалять не нужно — это осознанное исключение
 * из правила «мёртвых сущностей нет».
 */
@Entity
@Table(name = "refresh_sessions")
public class RefreshSession {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private long userAccountId;
    @Column(nullable = false)
    private String tokenHash;
    @Column(nullable = false)
    private UUID family;
    @Column(nullable = false)
    private Instant expiresAt;
    @Column(nullable = false)
    private boolean revoked;
    @CreationTimestamp @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected RefreshSession() {}

    public RefreshSession(long userAccountId, String tokenHash, UUID family, Instant expiresAt) {
        this.userAccountId = userAccountId;
        this.tokenHash = tokenHash;
        this.family = family;
        this.expiresAt = expiresAt;
    }

    public Long getId() { return id; }
    public long getUserAccountId() { return userAccountId; }
    public String getTokenHash() { return tokenHash; }
    public UUID getFamily() { return family; }
    public Instant getExpiresAt() { return expiresAt; }
    public boolean isRevoked() { return revoked; }
    public Instant getCreatedAt() { return createdAt; }
    public void revoke() { revoked = true; }
}