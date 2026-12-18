package com.infsys.schedule.application;

import com.infsys.schedule.domain.RecurrenceType;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public record RecurringRuleView(
        long id,
        long studentId,
        String studentName,
        Long courseId,
        String courseTitle,
        RecurrenceType recurrenceType,
        int intervalValue,
        List<Short> daysOfWeek,
        short dayOfWeek,
        LocalTime localTime,
        String timezone,
        int durationMinutes,
        LocalDate startsOn,
        LocalDate endsOn) {
}
