package com.infsys.curriculum.persistence;

import jakarta.persistence.*;

/**
 * Урок шаблона (TemplateLesson): строка списка шаблона курса.
 *
 * <p>Идентификатор стабилен — на него ссылаются уроки учеников, поэтому
 * перестановка позиции наследование не ломает. Уроки не удаляются физически:
 * {@code archived} помечает «удалён из шаблона».
 */
@Entity
@Table(name = "template_lessons")
public class TemplateLesson {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private long templateId;
    @Column(nullable = false)
    private int position;
    @Column(nullable = false)
    private String title;
    private String description;
    @Column(nullable = false)
    private boolean archived;

    protected TemplateLesson() {}

    public TemplateLesson(long templateId, int position, String title) {
        this.templateId = templateId;
        this.position = position;
        this.title = title;
    }

    public Long getId() { return id; }
    public long getTemplateId() { return templateId; }
    public int getPosition() { return position; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public boolean isArchived() { return archived; }

    public void setPosition(int position) { this.position = position; }

    public void updateContent(String title, String description) {
        this.title = title;
        this.description = description;
    }

    public void setArchived(boolean archived) { this.archived = archived; }
}
