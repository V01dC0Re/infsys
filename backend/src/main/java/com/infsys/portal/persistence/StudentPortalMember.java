package com.infsys.portal.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.CreationTimestamp;

import java.io.Serializable;
import java.time.Instant;
import java.util.Objects;

@Entity
@Table(name = "student_portal_members")
public class StudentPortalMember {
    @EmbeddedId
    private Key id;

    @Column(nullable = false)
    private String joinedShareToken;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private Instant addedAt;

    protected StudentPortalMember() {}

    public StudentPortalMember(long portalId, long studentProfileId, String joinedShareToken) {
        this.id = new Key(portalId, studentProfileId);
        this.joinedShareToken = joinedShareToken;
    }

    public Key getId() { return id; }
    public String getJoinedShareToken() { return joinedShareToken; }
    public Instant getAddedAt() { return addedAt; }
    public void setJoinedShareToken(String joinedShareToken) { this.joinedShareToken = joinedShareToken; }

    @Embeddable
    public static class Key implements Serializable {
        @Column(name = "portal_id")
        private long portalId;

        @Column(name = "student_profile_id")
        private long studentProfileId;

        protected Key() {}

        public Key(long portalId, long studentProfileId) {
            this.portalId = portalId;
            this.studentProfileId = studentProfileId;
        }

        public long getPortalId() { return portalId; }
        public long getStudentProfileId() { return studentProfileId; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof Key key)) return false;
            return portalId == key.portalId && studentProfileId == key.studentProfileId;
        }

        @Override
        public int hashCode() {
            return Objects.hash(portalId, studentProfileId);
        }
    }
}
