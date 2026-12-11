package com.infsys.curriculum.persistence;

import jakarta.persistence.*;

@Entity
@Table(name = "study_plans")
public class StudyPlan {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private long studentId;
    private Long templateId;
    @Column(nullable = false)
    private String title = "Учебный план";

    protected StudyPlan() {}

    public StudyPlan(long studentId, Long templateId) {
        this(studentId, templateId, "Учебный план");
    }

    public StudyPlan(long studentId, Long templateId, String title) {
        this.studentId = studentId;
        this.templateId = templateId;
        this.title = title;
    }

    public Long getId() { return id; }
    public long getStudentId() { return studentId; }
    public Long getTemplateId() { return templateId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
}
