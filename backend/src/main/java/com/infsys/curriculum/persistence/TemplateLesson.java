package com.infsys.curriculum.persistence;

import jakarta.persistence.*;

import java.time.Instant;

/**
 * Урок шаблона (TemplateLesson): строка списка шаблона курса.
 *
 * <p>Идентификатор стабилен — на него ссылаются уроки учеников, поэтому
 * перестановка позиции наследование не ломает. Уроки не удаляются физически:
 * {@code archived} помечает «удалён из шаблона», а {@code contentUpdatedAt}
 * кормит бейдж «обновлено преподавателем».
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
    private Integer durationMinutes;
    @Column(nullable = false)
    private boolean archived;
    @Column(nullable = false)
    private Instant contentUpdatedAt = Instant.now();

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
    public Integer getDurationMinutes() { return durationMinutes; }
    public boolean isArchived() { return archived; }
    public Instant getContentUpdatedAt() { return contentUpdatedAt; }

    /** Перестановка не меняет контент, поэтому время изменения не трогаем. */
    public void setPosition(int position) { this.position = position; }

    public void updateContent(String title, String description, Integer durationMinutes, Instant changedAt) {
        this.title = title;
        this.description = description;
        this.durationMinutes = durationMinutes;
        this.contentUpdatedAt = changedAt;
    }

    public void setArchived(boolean archived) { this.archived = archived; }
}
