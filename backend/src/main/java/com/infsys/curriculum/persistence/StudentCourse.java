package com.infsys.curriculum.persistence;

import jakarta.persistence.*;

/**
 * Курс ученика (StudentCourse): структура скопирована при назначении,
 * контент читается из шаблона.
 *
 * <p>Поля курса (название, описание) хранятся в шаблоне; здесь лежит только
 * разреженный оверлей: {@code null} — поле не переопределено и наследуется,
 * значение — переопределено (пустая строка — переопределено пустым).
 */
@Entity
@Table(name = "student_courses")
public class StudentCourse {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private long studentId;
    private Long templateId;
    private String overrideTitle;
    private String overrideDescription;
    /** {@code null/false} — материалы курса наследуются из шаблона. */
    private Boolean overrideMaterials;

    protected StudentCourse() {}

    public StudentCourse(long studentId, Long templateId) {
        this.studentId = studentId;
        this.templateId = templateId;
    }

    public Long getId() { return id; }
    public long getStudentId() { return studentId; }
    public Long getTemplateId() { return templateId; }
    public String getOverrideTitle() { return overrideTitle; }
    public String getOverrideDescription() { return overrideDescription; }
    public boolean isMaterialsOverridden() { return Boolean.TRUE.equals(overrideMaterials); }

    public void overrideTitle(String value) { this.overrideTitle = value; }
    public void overrideDescription(String value) { this.overrideDescription = value; }
    public void resetTitle() { this.overrideTitle = null; }
    public void resetDescription() { this.overrideDescription = null; }
    public void overrideMaterials(boolean value) { this.overrideMaterials = value ? Boolean.TRUE : null; }
    public void resetMaterials() { this.overrideMaterials = null; }
}
