package com.infsys.students.persistence;

import jakarta.persistence.*;

@Entity
@Table(name = "student_profiles")
public class StudentProfile {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private long tutorId;
    @Column(nullable = false)
    private String firstName;
    private String lastName;
    private String notes;
    private String shareToken;

    protected StudentProfile() {}

    public StudentProfile(long tutorId, String firstName) {
        this.tutorId = tutorId;
        this.firstName = firstName;
    }

    public Long getId() { return id; }
    public long getTutorId() { return tutorId; }
    public String getFirstName() { return firstName; }
    public String getLastName() { return lastName; }
    public String getNotes() { return notes; }
    public String getShareToken() { return shareToken; }
    public void setFirstName(String firstName) { this.firstName = firstName; }
    public void setLastName(String lastName) { this.lastName = lastName; }
    public void setNotes(String notes) { this.notes = notes; }
    public void setShareToken(String shareToken) { this.shareToken = shareToken; }
}
