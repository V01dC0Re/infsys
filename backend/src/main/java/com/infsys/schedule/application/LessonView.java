package com.infsys.schedule.application;

import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.schedule.domain.LessonStatus;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record LessonView(
        long id,
        long studentId,
        String studentName,
        String studentBoardUrl,
        Instant startAt,
        Instant endAt,
        LessonStatus status,
        int version,
        Long recurringRuleId,
        LocalDate sourceInstanceDate,
        List<LessonTopicSummary> topics) {
}
