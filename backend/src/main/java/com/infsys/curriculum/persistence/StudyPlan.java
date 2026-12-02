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

    protected StudyPlan() {}

    public StudyPlan(long studentId, Long templateId) {
        this.studentId = studentId;
        this.templateId = templateId;
    }

    public Long getId() { return id; }
    public long getStudentId() { return studentId; }
    public Long getTemplateId() { return templateId; }
}