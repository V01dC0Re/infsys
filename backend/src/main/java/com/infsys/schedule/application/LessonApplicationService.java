package com.infsys.schedule.application;

import com.infsys.common.application.ConflictException;
import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.schedule.persistence.LessonCancellation;
import com.infsys.schedule.persistence.LessonRepository;
import com.infsys.students.application.StudentService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
public class LessonApplicationService {
    private static final List<LessonStatus> ACTIVE_STATUSES =
            List.of(LessonStatus.SCHEDULED, LessonStatus.RESCHEDULED);

    private final ScheduleService scheduleService;
    private final LessonRepository lessons;
    private final LessonCancellation lessonCancellation;
    private final StudentService studentService;
    private final StudentCourseService courseService;

    public LessonApplicationService(ScheduleService scheduleService,
                                    LessonRepository lessons,
                                    LessonCancellation lessonCancellation,
                                    StudentService studentService,
                                    StudentCourseService courseService) {
        this.scheduleService = scheduleService;
        this.lessons = lessons;
        this.lessonCancellation = lessonCancellation;
        this.studentService = studentService;
        this.courseService = courseService;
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
        var topicsByLessonId = courseService.findTopicsByClassIds(lessonIds);

        var items = result.lessons().stream()
                .map(lesson -> {
                    var student = studentsById.get(lesson.getStudentId());
                    var studentName = student != null ? student.displayName() : "Ученик #" + lesson.getStudentId();
                    var topics = topicsByLessonId.getOrDefault(lesson.getId(), List.of());
                    return toView(lesson, studentName, topics);
                })
                .toList();
        return new CalendarView(tutorId, result.timeZone(), result.bufferMinutes(), items);
    }

    @Transactional
    public LessonView createLesson(long tutorId, long studentId, Instant startAt, Instant endAt) {
        return createLesson(tutorId, studentId, startAt, endAt, null, false);
    }

    @Transactional
    public LessonView createLesson(long tutorId,
                                   long studentId,
                                   Instant startAt,
                                   Instant endAt,
                                   Long courseId,
                                   boolean fillUpcomingEmpty) {
        scheduleService.validateInterval(startAt, endAt);
        var tutor = scheduleService.lockTutor(tutorId);
        var student = studentService.requireOwned(tutorId, studentId);
        if (courseId != null) {
            courseService.requireOwnedCourseForStudent(tutorId, studentId, courseId);
        }
        scheduleService.ensureSlotAvailable(tutorId, tutor.getBufferMinutes(), startAt, endAt, null);

        var saved = lessons.saveAndFlush(new Lesson(tutorId, studentId, startAt, endAt));
        if (courseId != null) {
            var targetIds = new ArrayList<Long>();
            targetIds.add(saved.getId());
            if (fillUpcomingEmpty) {
                var upcoming = lessons.findUpcomingStudentLessons(
                                tutorId, studentId, ACTIVE_STATUSES, saved.getStartAt())
                        .stream()
                        .filter(l -> !Objects.equals(l.getId(), saved.getId())
                                && l.getStartAt().isAfter(saved.getStartAt()))
                        .map(Lesson::getId)
                        .toList();
                if (!upcoming.isEmpty()) {
                    var assignedMap = courseService.findTopicsByClassIds(upcoming);
                    for (var upcomingId : upcoming) {
                        if (assignedMap.getOrDefault(upcomingId, List.of()).isEmpty()) {
                            targetIds.add(upcomingId);
                        }
                    }
                }
            }
            courseService.autoAssignCourseLessons(tutorId, studentId, courseId, targetIds);
            return buildDetailedView(tutorId, saved);
        }
        return toView(saved, student.displayName(), List.of());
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
        courseService.syncStudentCourses(tutorId, saved.getStudentId());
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
        courseService.syncStudentCourses(tutorId, updated.getStudentId());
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

    @Transactional(readOnly = true)
    public LessonView getLessonView(long tutorId, long lessonId) {
        return buildDetailedView(tutorId, requireOwnedLesson(tutorId, lessonId));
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
        var topics = courseService.findTopicsForClass(lesson.getId());
        return toView(lesson, student.displayName(), topics);
    }

    private static LessonView toView(Lesson lesson,
                                     String studentName,
                                     List<LessonTopicSummary> topics) {
        var version = lesson.getVersion() != null ? lesson.getVersion() : 0;
        return new LessonView(
                lesson.getId(),
                lesson.getStudentId(),
                studentName,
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
