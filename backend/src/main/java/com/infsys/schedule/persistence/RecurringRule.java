package com.infsys.schedule.persistence;

import jakarta.persistence.*;

import java.time.LocalDate;
import java.time.LocalTime;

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
    public void setDayOfWeek(short dayOfWeek) { this.dayOfWeek = dayOfWeek; }
    public void setLocalTime(LocalTime localTime) { this.localTime = localTime; }
    public void setTimezone(String timezone) { this.timezone = timezone; }
    public void setDurationMinutes(int durationMinutes) { this.durationMinutes = durationMinutes; }
    public void setStartsOn(LocalDate startsOn) { this.startsOn = startsOn; }
    public void setEndsOn(LocalDate endsOn) { this.endsOn = endsOn; }
}