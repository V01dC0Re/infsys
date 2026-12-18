package com.infsys.schedule.persistence;

import com.infsys.schedule.domain.RecurrenceType;
import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.stream.Collectors;

@Entity
@Table(name = "recurring_rules")
public class RecurringRule {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private long studentId;
    @Column(nullable = false)
    private short dayOfWeek;
    @Column(nullable = false)
    private LocalTime localTime;
    @Column(nullable = false)
    private String timezone = "Europe/Moscow";
    @Column(nullable = false)
    private int durationMinutes;
    @Column(nullable = false)
    private LocalDate startsOn;
    private LocalDate endsOn;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RecurrenceType recurrenceType = RecurrenceType.WEEKLY;
    @Column(nullable = false)
    private int intervalValue = 1;
    private String daysOfWeek;
    private Long courseId;

    protected RecurringRule() {}

    public RecurringRule(long studentId, short dayOfWeek, LocalTime localTime, int durationMinutes,
                         LocalDate startsOn) {
        this.studentId = studentId;
        this.dayOfWeek = dayOfWeek;
        this.localTime = localTime;
        this.durationMinutes = durationMinutes;
        this.startsOn = startsOn;
    }

    public Long getId() { return id; }
    public long getStudentId() { return studentId; }
    public short getDayOfWeek() { return dayOfWeek; }
    public LocalTime getLocalTime() { return localTime; }
    public String getTimezone() { return timezone; }
    public int getDurationMinutes() { return durationMinutes; }
    public LocalDate getStartsOn() { return startsOn; }
    public LocalDate getEndsOn() { return endsOn; }
    public RecurrenceType getRecurrenceType() { return recurrenceType; }
    public int getIntervalValue() { return intervalValue; }
    public String getDaysOfWeek() { return daysOfWeek; }
    public Long getCourseId() { return courseId; }

    public List<Short> getEffectiveDaysOfWeek() {
        if (daysOfWeek == null || daysOfWeek.isBlank()) {
            return List.of(dayOfWeek);
        }
        return Arrays.stream(daysOfWeek.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(Short::parseShort)
                .distinct()
                .sorted()
                .toList();
    }

    public void setDayOfWeek(short dayOfWeek) { this.dayOfWeek = dayOfWeek; }
    public void setLocalTime(LocalTime localTime) { this.localTime = localTime; }
    public void setTimezone(String timezone) { this.timezone = timezone; }
    public void setDurationMinutes(int durationMinutes) { this.durationMinutes = durationMinutes; }
    public void setStartsOn(LocalDate startsOn) { this.startsOn = startsOn; }
    public void setEndsOn(LocalDate endsOn) { this.endsOn = endsOn; }
    public void setRecurrenceType(RecurrenceType recurrenceType) { this.recurrenceType = recurrenceType; }
    public void setIntervalValue(int intervalValue) { this.intervalValue = intervalValue; }
    public void setCourseId(Long courseId) { this.courseId = courseId; }

    public void setWeeklyDays(Collection<Short> days) {
        var normalized = days.stream()
                .distinct()
                .sorted()
                .toList();
        this.dayOfWeek = normalized.get(0);
        this.daysOfWeek = normalized.stream()
                .map(String::valueOf)
                .collect(Collectors.joining(","));
    }
}
