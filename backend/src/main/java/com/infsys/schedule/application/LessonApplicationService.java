package com.infsys.schedule.application;

import com.infsys.common.application.ConflictException;
import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.LessonTopicsQueryService;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.schedule.persistence.LessonCancellation;
import com.infsys.schedule.persistence.LessonRepository;
import com.infsys.students.application.StudentService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Service
public class LessonApplicationService {
    private final ScheduleService scheduleService;
    private final LessonRepository lessons;
    private final LessonCancellation lessonCancellation;
    private final StudentService studentService;
    private final LessonTopicsQueryService topicsQueryService;

    public LessonApplicationService(ScheduleService scheduleService,
                                    LessonRepository lessons,
                                    LessonCancellation lessonCancellation,
                                    StudentService studentService,
                                    LessonTopicsQueryService topicsQueryService) {
        this.scheduleService = scheduleService;
        this.lessons = lessons;
        this.lessonCancellation = lessonCancellation;
        this.studentService = studentService;
        this.topicsQueryService = topicsQueryService;
    }

    @Transactional(readOnly = true)
    public CalendarView getCalendar(long tutorId, Instant from, Instant to, boolean includeCancelled) {
        var result = scheduleService.findCalendarLessons(tutorId, from, to, includeCancelled);
        if (result.lessons().isEmpty()) {
            return new CalendarView(tutorId, result.timeZone(), result.bufferMinutes(), List.of());
        }
        var studentIds = result.lessons().stream().map(Lesson::getStudentId).distinct().toList();
        var lessonIds = result.lessons().stream().map(Lesson::getId).toList();
        var studentsById = studentService.findMapByIds(tutorId, studentIds);
        var topicsByLessonId = topicsQueryService.findTopicsByLessonIds(lessonIds);

        var items = result.lessons().stream()
                .map(lesson -> {
                    var student = studentsById.get(lesson.getStudentId());
                    var studentName = student != null ? student.displayName() : "Ученик #" + lesson.getStudentId();
                    var boardUrl = student != null ? student.boardUrl() : null;
                    var topics = topicsByLessonId.getOrDefault(lesson.getId(), List.of());
                    return toView(lesson, studentName, boardUrl, topics);
                })
                .toList();
        return new CalendarView(tutorId, result.timeZone(), result.bufferMinutes(), items);
    }

    @Transactional
    public LessonView createLesson(long tutorId, long studentId, Instant startAt, Instant endAt) {
        scheduleService.validateInterval(startAt, endAt);
        var tutor = scheduleService.lockTutor(tutorId);
        var student = studentService.requireOwned(tutorId, studentId);
        scheduleService.ensureSlotAvailable(tutorId, tutor.getBufferMinutes(), startAt, endAt, null);

        var saved = lessons.saveAndFlush(new Lesson(tutorId, studentId, startAt, endAt));
        return toView(saved, student.displayName(), student.boardUrl(), List.of());
    }

    @Transactional
    public LessonView rescheduleLesson(long tutorId,
                                       long lessonId,
                                       int expectedVersion,
                                       Instant startAt,
                                       Instant endAt) {
        scheduleService.validateInterval(startAt, endAt);
        var tutor = scheduleService.lockTutor(tutorId);
        var lesson = requireOwnedLesson(tutorId, lessonId);

        if (lesson.getStatus() == LessonStatus.COMPLETED) {
            throw new ConflictException("INVALID_STATUS_TRANSITION", "Проведённое занятие нельзя перенести");
        }
        if (lesson.getStatus() == LessonStatus.CANCELLED) {
            throw new ConflictException("INVALID_STATUS_TRANSITION", "Отменённое занятие нельзя перенести");
        }
        requireMatchingVersion(lesson, expectedVersion);

        scheduleService.ensureSlotAvailable(tutorId, tutor.getBufferMinutes(), startAt, endAt, lessonId);
        lesson.setInterval(startAt, endAt);
        lesson.setStatus(LessonStatus.RESCHEDULED);

        var saved = lessons.saveAndFlush(lesson);
        return buildDetailedView(tutorId, saved);
    }

    @Transactional
    public LessonView cancelLesson(long tutorId, long lessonId, int expectedVersion) {
        scheduleService.lockTutor(tutorId);
        var lesson = requireOwnedLesson(tutorId, lessonId);

        if (lesson.getStatus() == LessonStatus.CANCELLED) {
            return buildDetailedView(tutorId, lesson);
        }
        if (lesson.getStatus() == LessonStatus.COMPLETED) {
            throw new ConflictException("INVALID_STATUS_TRANSITION", "Проведённое занятие нельзя отменить");
        }
        requireMatchingVersion(lesson, expectedVersion);

        lessonCancellation.cancelAndReassign(tutorId, lessonId);
        var updated = requireOwnedLesson(tutorId, lessonId);
        return buildDetailedView(tutorId, updated);
    }

    @Transactional
    public LessonView completeLesson(long tutorId, long lessonId, int expectedVersion) {
        scheduleService.lockTutor(tutorId);
        var lesson = requireOwnedLesson(tutorId, lessonId);

        if (lesson.getStatus() == LessonStatus.CANCELLED) {
            throw new ConflictException("INVALID_STATUS_TRANSITION",
                    "Отменённое занятие нельзя отметить проведённым");
        }
        requireMatchingVersion(lesson, expectedVersion);
        if (lesson.getStatus() == LessonStatus.COMPLETED) {
            return buildDetailedView(tutorId, lesson);
        }

        lesson.setStatus(LessonStatus.COMPLETED);
        var saved = lessons.saveAndFlush(lesson);
        return buildDetailedView(tutorId, saved);
    }

    private Lesson requireOwnedLesson(long tutorId, long lessonId) {
        return lessons.findByIdAndTutorId(lessonId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Занятие не найдено: " + lessonId));
    }

    private void requireMatchingVersion(Lesson lesson, int expectedVersion) {
        if (!Objects.equals(lesson.getVersion(), expectedVersion)) {
            throw new ConflictException(
                    "VERSION_CONFLICT",
                    "Занятие было изменено другим запросом. Обновите расписание и повторите попытку.");
        }
    }

    private LessonView buildDetailedView(long tutorId, Lesson lesson) {
        var student = studentService.requireOwned(tutorId, lesson.getStudentId());
        var topics = topicsQueryService.findTopicsForLesson(lesson.getId());
        return toView(lesson, student.displayName(), student.boardUrl(), topics);
    }

    private static LessonView toView(Lesson lesson,
                                     String studentName,
                                     String studentBoardUrl,
                                     List<LessonTopicSummary> topics) {
        var version = lesson.getVersion() != null ? lesson.getVersion() : 0;
        return new LessonView(
                lesson.getId(),
                lesson.getStudentId(),
                studentName,
                studentBoardUrl,
                lesson.getStartAt(),
                lesson.getEndAt(),
                lesson.getStatus(),
                version,
                lesson.getRecurringRuleId(),
                lesson.getSourceInstanceDate(),
                topics);
    }

    public record CalendarView(long tutorId, String timeZone, int bufferMinutes, List<LessonView> lessons) {
    }
}
