package com.infsys.curriculum.persistence;

import jakarta.persistence.*;

@Entity
@Table(name = "plan_items")
public class PlanItem {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private long studyPlanId;
    private Long sourceTopicId;
    private Long lessonId;
    @Column(nullable = false)
    private short lessonPosition;
    @Column(nullable = false)
    private int position;
    @Column(nullable = false)
    private String title;
    private String description;
    @Column(nullable = false)
    private int priority;
    @Column(nullable = false)
    private boolean completed;

    protected PlanItem() {}

    public PlanItem(long studyPlanId, Long sourceTopicId, int position, String title) {
        this.studyPlanId = studyPlanId;
        this.sourceTopicId = sourceTopicId;
        this.position = position;
        this.title = title;
    }

    public Long getId() { return id; }
    public long getStudyPlanId() { return studyPlanId; }
    public Long getSourceTopicId() { return sourceTopicId; }
    public Long getLessonId() { return lessonId; }
    public short getLessonPosition() { return lessonPosition; }
    public int getPosition() { return position; }
    public String getTitle() { return title; }
    public String getDescription() { return description; }
    public int getPriority() { return priority; }
    public boolean isCompleted() { return completed; }
    public void setPosition(int position) { this.position = position; }
    public void setTitle(String title) { this.title = title; }
    public void setDescription(String description) { this.description = description; }
    public void setPriority(int priority) { this.priority = priority; }
    public void setCompleted(boolean completed) { this.completed = completed; }

    public void assignToLesson(long lessonId, short lessonPosition) {
        this.lessonId = lessonId;
        this.lessonPosition = lessonPosition;
    }

    public void unassignFromLesson() {
        this.lessonId = null;
        this.lessonPosition = 0;
    }
}