package com.infsys.curriculum.persistence;

import jakarta.persistence.*;

@Entity
@Table(name = "course_templates")
public class CourseTemplate {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private long tutorId;
    @Column(nullable = false)
    private String title;
    private String description;

    protected CourseTemplate() {}

    public CourseTemplate(long tutorId, String title) {
        this.tutorId = tutorId;
        this.title = title;
    }

    public CourseTemplate(long tutorId, String title, String description) {
        this.tutorId = tutorId;
        this.title = title;
        this.description = description;
    }

    public Long getId() { return id; }
    public long getTutorId() { return tutorId; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public void setTitle(String title) { this.title = title; }
    public void setDescription(String description) { this.description = description; }
}
