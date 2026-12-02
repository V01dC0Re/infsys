package com.infsys.curriculum.persistence;

import jakarta.persistence.*;

@Entity
@Table(name = "template_topics")
public class TemplateTopic {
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

    protected TemplateTopic() {}

    public TemplateTopic(long templateId, int position, String title) {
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
    public void setPosition(int position) { this.position = position; }
    public void setTitle(String title) { this.title = title; }
    public void setDescription(String description) { this.description = description; }
    public void setDurationMinutes(Integer durationMinutes) { this.durationMinutes = durationMinutes; }
}