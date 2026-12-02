package com.infsys.schedule.persistence;

import com.infsys.schedule.domain.LessonStatus;
import jakarta.persistence.*;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "lessons")
public class Lesson {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private long tutorId;
    @Column(nullable = false)
    private long studentId;
    private Long recurringRuleId;
    private LocalDate sourceInstanceDate;
    @Column(nullable = false)
    private Instant startAt;
    @Column(nullable = false)
    private Instant endAt;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private LessonStatus status = LessonStatus.SCHEDULED;
    @Version
    private Integer version;
    @Column(nullable = false)
    private boolean homeworkChecked;
    @Column(nullable = false)
    private boolean materialsReady;
    @Column(nullable = false)
    private boolean linksAttached;
    @Column(nullable = false)
    private boolean homeworkFormulated;
    private Instant preparationUpdatedAt;

    protected Lesson() {}

    public Lesson(long tutorId, long studentId, Instant startAt, Instant endAt) {
        this.tutorId = tutorId;
        this.studentId = studentId;
        this.startAt = startAt;
        this.endAt = endAt;
    }

    public Long getId() { return id; }
    public long getTutorId() { return tutorId; }
    public long getStudentId() { return studentId; }
    public Long getRecurringRuleId() { return recurringRuleId; }
    public LocalDate getSourceInstanceDate() { return sourceInstanceDate; }
    public Instant getStartAt() { return startAt; }
    public Instant getEndAt() { return endAt; }
    public LessonStatus getStatus() { return status; }
    public Integer getVersion() { return version; }
    public boolean isHomeworkChecked() { return homeworkChecked; }
    public boolean isMaterialsReady() { return materialsReady; }
    public boolean isLinksAttached() { return linksAttached; }
    public boolean isHomeworkFormulated() { return homeworkFormulated; }
    public Instant getPreparationUpdatedAt() { return preparationUpdatedAt; }

    public void setRecurringSource(long ruleId, LocalDate instanceDate) {
        this.recurringRuleId = ruleId;
        this.sourceInstanceDate = instanceDate;
    }

    public void setInterval(Instant startAt, Instant endAt) {
        this.startAt = startAt;
        this.endAt = endAt;
    }

    public void setStatus(LessonStatus status) { this.status = status; }

    public void updatePreparation(boolean homeworkChecked, boolean materialsReady, boolean linksAttached,
                                  boolean homeworkFormulated, Instant changedAt) {
        this.homeworkChecked = homeworkChecked;
        this.materialsReady = materialsReady;
        this.linksAttached = linksAttached;
        this.homeworkFormulated = homeworkFormulated;
        this.preparationUpdatedAt = changedAt;
    }
}