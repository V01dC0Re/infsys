package com.infsys.schedule.application;

import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.schedule.persistence.LessonRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class LessonSummaryQueryService {
    private static final List<LessonStatus> ACTIVE_STATUSES =
            List.of(LessonStatus.SCHEDULED, LessonStatus.RESCHEDULED);

    private final LessonRepository lessons;

    public LessonSummaryQueryService(LessonRepository lessons) {
        this.lessons = lessons;
    }

    @Transactional(readOnly = true)
    public LessonBrief requireOwned(long tutorId, long lessonId) {
        var lesson = lessons.findByIdAndTutorId(lessonId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Занятие не найдено: " + lessonId));
        return toBrief(lesson);
    }

    @Transactional(readOnly = true)
    public Map<Long, LessonBrief> findMapByIds(long tutorId, Collection<Long> lessonIds) {
        if (lessonIds.isEmpty()) {
            return Map.of();
        }
        return lessons.findByTutorIdAndIdIn(tutorId, lessonIds).stream()
                .collect(Collectors.toMap(Lesson::getId, LessonSummaryQueryService::toBrief));
    }

    @Transactional(readOnly = true)
    public List<LessonBrief> findUpcomingForStudent(long tutorId, long studentId) {
        return lessons.findUpcomingStudentLessons(tutorId, studentId, ACTIVE_STATUSES, Instant.now()).stream()
                .map(LessonSummaryQueryService::toBrief)
                .toList();
    }

    private static LessonBrief toBrief(Lesson lesson) {
        return new LessonBrief(
                lesson.getId(),
                lesson.getStudentId(),
                lesson.getStartAt(),
                lesson.getEndAt(),
                lesson.getStatus(),
                lesson.getVersion() != null ? lesson.getVersion() : 0);
    }

    public record LessonBrief(
            long id,
            long studentId,
            Instant startAt,
            Instant endAt,
            LessonStatus status,
            int version) {
        public LessonBrief(long id, long studentId, Instant startAt, Instant endAt, LessonStatus status) {
            this(id, studentId, startAt, endAt, status, 0);
        }
    }
}
