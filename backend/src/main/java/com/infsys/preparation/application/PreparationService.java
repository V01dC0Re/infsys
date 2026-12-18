package com.infsys.preparation.application;

import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.schedule.application.SchedulePreparationAdapter;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.students.application.StudentService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@Service
public class PreparationService {
    private static final int CHECKLIST_ITEMS_PER_LESSON = 4;

    private final SchedulePreparationAdapter scheduleAdapter;
    private final StudentService studentService;
    private final StudentCourseService courseService;

    public PreparationService(SchedulePreparationAdapter scheduleAdapter,
                              StudentService studentService,
                              StudentCourseService courseService) {
        this.scheduleAdapter = scheduleAdapter;
        this.studentService = studentService;
        this.courseService = courseService;
    }

    @Transactional(readOnly = true)
    public DailyPreparationView getDailyPreparation(long tutorId, LocalDate requestedDate) {
        var date = requestedDate != null ? requestedDate : LocalDate.now(scheduleAdapter.zone());
        var dayLessons = scheduleAdapter.findActiveLessonsForDate(tutorId, date);
        if (dayLessons.isEmpty()) {
            return new DailyPreparationView(date, scheduleAdapter.zone().getId(), 0, 0, 0, 0, List.of());
        }

        var studentIds = dayLessons.stream().map(Lesson::getStudentId).distinct().toList();
        var lessonIds = dayLessons.stream().map(Lesson::getId).toList();
        var studentsById = studentService.findMapByIds(tutorId, studentIds);
        var topicsByLessonId = courseService.findTopicsByClassIds(lessonIds);

        var views = dayLessons.stream()
                .map(lesson -> {
                    var student = studentsById.get(lesson.getStudentId());
                    var studentName = student != null ? student.displayName() : "Ученик #" + lesson.getStudentId();
                    var topics = topicsByLessonId.getOrDefault(lesson.getId(), List.of());
                    return toLessonView(lesson, studentName, topics);
                })
                .toList();

        int totalChecks = views.size() * CHECKLIST_ITEMS_PER_LESSON;
        int completedChecks = views.stream().mapToInt(PreparationLessonView::completedCount).sum();
        int readinessPercent = totalChecks == 0 ? 0 : (int) Math.round(completedChecks * 100.0 / totalChecks);

        return new DailyPreparationView(
                date,
                scheduleAdapter.zone().getId(),
                views.size(),
                completedChecks,
                totalChecks,
                readinessPercent,
                views);
    }

    @Transactional
    public PreparationLessonView updateChecklist(long tutorId,
                                               long lessonId,
                                               int expectedVersion,
                                               boolean homeworkChecked,
                                               boolean materialsReady,
                                               boolean linksAttached,
                                               boolean homeworkFormulated) {
        var updated = scheduleAdapter.updatePreparation(
                tutorId, lessonId, expectedVersion,
                homeworkChecked, materialsReady, linksAttached, homeworkFormulated);
        var student = studentService.requireOwned(tutorId, updated.getStudentId());
        var topics = courseService.findTopicsForClass(updated.getId());
        return toLessonView(updated, student.displayName(), topics);
    }

    private static PreparationLessonView toLessonView(Lesson lesson,
                                                      String studentName,
                                                      List<LessonTopicSummary> topics) {
        int completedCount = (lesson.isHomeworkChecked() ? 1 : 0)
                + (lesson.isMaterialsReady() ? 1 : 0)
                + (lesson.isLinksAttached() ? 1 : 0)
                + (lesson.isHomeworkFormulated() ? 1 : 0);
        int version = lesson.getVersion() != null ? lesson.getVersion() : 0;
        return new PreparationLessonView(
                lesson.getId(),
                lesson.getStudentId(),
                studentName,
                lesson.getStartAt(),
                lesson.getEndAt(),
                lesson.getStatus(),
                version,
                lesson.isHomeworkChecked(),
                lesson.isMaterialsReady(),
                lesson.isLinksAttached(),
                lesson.isHomeworkFormulated(),
                completedCount,
                lesson.getPreparationUpdatedAt(),
                topics);
    }

    public record DailyPreparationView(
            LocalDate date,
            String timeZone,
            int totalLessons,
            int completedChecks,
            int totalChecks,
            int readinessPercent,
            List<PreparationLessonView> lessons) {
    }

    public record PreparationLessonView(
            long id,
            long studentId,
            String studentName,
            Instant startAt,
            Instant endAt,
            LessonStatus status,
            int version,
            boolean homeworkChecked,
            boolean materialsReady,
            boolean linksAttached,
            boolean homeworkFormulated,
            int completedCount,
            Instant preparationUpdatedAt,
            List<LessonTopicSummary> topics) {
    }
}
