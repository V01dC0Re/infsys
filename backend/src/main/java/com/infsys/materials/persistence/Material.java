package com.infsys.materials.persistence;

import com.infsys.materials.domain.MaterialStatus;
import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "materials")
public class Material {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private long ownerId;
    @Column(nullable = false)
    private String originalName;
    @Column(nullable = false)
    private String storageKey;
    @Column(nullable = false)
    private String mimeType;
    @Column(nullable = false)
    private long sizeBytes;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private MaterialStatus status = MaterialStatus.PENDING;
    @CreationTimestamp @Column(nullable = false, updatable = false)
    private Instant createdAt;

    protected Material() {}

    public Material(long ownerId, String originalName, String storageKey, String mimeType, long sizeBytes) {
        this.ownerId = ownerId;
        this.originalName = originalName;
        this.storageKey = storageKey;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
    }

    public Long getId() { return id; }
    public long getOwnerId() { return ownerId; }
    public String getOriginalName() { return originalName; }
    public String getStorageKey() { return storageKey; }
    public String getMimeType() { return mimeType; }
    public long getSizeBytes() { return sizeBytes; }
    public MaterialStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public void setStatus(MaterialStatus status) { this.status = status; }
}