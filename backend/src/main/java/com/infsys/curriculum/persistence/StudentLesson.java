package com.infsys.curriculum.persistence;

import com.infsys.curriculum.domain.StudentLessonState;
import jakarta.persistence.*;

import java.time.Instant;

/**
 * Урок ученика (StudentLesson): одна строка = один урок в списке ученика.
 *
 * <p>Ссылка {@code templateLessonId} — единственный канал наследования;
 * пустое значение означает собственный урок ученика, контент которого целиком
 * лежит в оверлее. Оверлей разреженный: {@code null} — поле наследуется
 * из шаблона, значение — переопределено. Снимок заполняется один раз при
 * прохождении и с этого момента заменяет и оверлей, и шаблон.
 *
 * <p>{@code position} живёт независимо от шаблона, {@code priority} —
 * организация списка, а не контент.
 */
@Entity
@Table(name = "student_lessons")
public class StudentLesson {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private long courseId;
    private Long templateLessonId;
    private Long lessonId;
    @Column(nullable = false)
    private short lessonPosition;
    @Column(nullable = false)
    private int position;
    @Column(nullable = false)
    private int priority;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private StudentLessonState state = StudentLessonState.PLANNED;
    private String overrideTitle;
    private String overrideDescription;
    private Integer overrideDurationMinutes;
    private String snapshotTitle;
    private String snapshotDescription;
    private Integer snapshotDurationMinutes;
    private Instant lastViewedAt;

    protected StudentLesson() {}

    public StudentLesson(long courseId, Long templateLessonId, int position, String overrideTitle) {
        this.courseId = courseId;
        this.templateLessonId = templateLessonId;
        this.position = position;
        this.overrideTitle = overrideTitle;
    }

    public Long getId() { return id; }
    public long getCourseId() { return courseId; }
    public Long getTemplateLessonId() { return templateLessonId; }
    public Long getLessonId() { return lessonId; }
    public short getLessonPosition() { return lessonPosition; }
    public int getPosition() { return position; }
    public int getPriority() { return priority; }
    public StudentLessonState getState() { return state; }
    public String getOverrideTitle() { return overrideTitle; }
    public String getOverrideDescription() { return overrideDescription; }
    public Integer getOverrideDurationMinutes() { return overrideDurationMinutes; }
    public String getSnapshotTitle() { return snapshotTitle; }
    public String getSnapshotDescription() { return snapshotDescription; }
    public Integer getSnapshotDurationMinutes() { return snapshotDurationMinutes; }
    public Instant getLastViewedAt() { return lastViewedAt; }

    public boolean isDone() { return state == StudentLessonState.DONE; }

    public void setPosition(int position) { this.position = position; }
    public void setPriority(int priority) { this.priority = priority; }

    /**
     * Пофайловая запись оверлея (§4.3): меняется только то поле, которое
     * пришло в запросе. {@code null} — поле не трогаем, поэтому остальные
     * поля продолжают наследоваться из шаблона и не «замораживаются».
     * Пустая строка — осознанное «переопределено пустым».
     */
    public void overrideTitle(String value) { this.overrideTitle = value; }
    public void overrideDescription(String value) { this.overrideDescription = value; }
    public void overrideDurationMinutes(Integer value) { this.overrideDurationMinutes = value; }
    public void resetTitle() { this.overrideTitle = null; }
    public void resetDescription() { this.overrideDescription = null; }
    public void resetDurationMinutes() { this.overrideDurationMinutes = null; }

    public void resetOverride() {
        this.overrideTitle = null;
        this.overrideDescription = null;
        this.overrideDurationMinutes = null;
    }

    /** Отвязка от шаблона: урок становится собственным (§4.8). */
    public void detachFromTemplate() {
        this.templateLessonId = null;
    }

    /** Свой урок после удаления шаблона: контент уже в оверлее, наследовать неоткуда. */
    public void clearTemplateReference() {
        this.templateLessonId = null;
    }

    /**
     * Прохождение урока: контент замораживается снимком, состояние — DONE.
     * Переопределения становятся недоступны, поэтому записи в них больше нет.
     */
    public void complete(String snapshotTitle, String snapshotDescription, Integer snapshotDurationMinutes) {
        this.snapshotTitle = snapshotTitle;
        this.snapshotDescription = snapshotDescription;
        this.snapshotDurationMinutes = snapshotDurationMinutes;
        this.state = StudentLessonState.DONE;
        this.overrideTitle = null;
        this.overrideDescription = null;
        this.overrideDurationMinutes = null;
    }

    public void markViewed(Instant viewedAt) { this.lastViewedAt = viewedAt; }

    public void assignToLesson(long lessonId, short lessonPosition) {
        this.lessonId = lessonId;
        this.lessonPosition = lessonPosition;
    }

    public void unassignFromLesson() {
        this.lessonId = null;
        this.lessonPosition = 0;
    }
}
