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

    protected CourseTemplate() {}

    public CourseTemplate(long tutorId, String title) {
        this.tutorId = tutorId;
        this.title = title;
    }

    public Long getId() { return id; }
    public long getTutorId() { return tutorId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
}