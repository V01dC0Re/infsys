package com.infsys.schedule.api;

import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.identity.application.TutorContext;
import com.infsys.schedule.application.LessonApplicationService;
import com.infsys.schedule.application.LessonView;
import com.infsys.schedule.domain.LessonStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/lessons")
public class LessonController {
    private final LessonApplicationService service;
    private final TutorContext tutorContext;

    public LessonController(LessonApplicationService service, TutorContext tutorContext) {
        this.service = service;
        this.tutorContext = tutorContext;
    }

    @GetMapping
    public CalendarResponse list(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(defaultValue = "false") boolean includeCancelled) {
        var tutorId = tutorContext.tutorId();
        var calendar = service.getCalendar(tutorId, from.toInstant(), to.toInstant(), includeCancelled);
        return new CalendarResponse(
                calendar.tutorId(),
                calendar.timeZone(),
                calendar.bufferMinutes(),
                calendar.lessons().stream().map(LessonController::toDto).toList());
    }

    @PostMapping
    public ResponseEntity<LessonDto> create(@Valid @RequestBody CreateLessonRequest request) {
        var tutorId = tutorContext.tutorId();
        var created = request.courseId() != null
                ? service.createLesson(
                        tutorId,
                        request.studentId(),
                        request.startAt().toInstant(),
                        request.endAt().toInstant(),
                        request.courseId(),
                        Boolean.TRUE.equals(request.fillUpcomingEmpty()))
                : service.createLesson(
                        tutorId,
                        request.studentId(),
                        request.startAt().toInstant(),
                        request.endAt().toInstant());
        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(created));
    }

    @PostMapping("/{id}/reschedule")
    public LessonDto reschedule(@PathVariable long id,
                                @Valid @RequestBody RescheduleLessonRequest request) {
        var tutorId = tutorContext.tutorId();
        var updated = service.rescheduleLesson(
                tutorId,
                id,
                request.version(),
                request.startAt().toInstant(),
                request.endAt().toInstant());
        return toDto(updated);
    }

    @PostMapping("/{id}/cancel")
    public LessonDto cancel(@PathVariable long id,
                            @Valid @RequestBody VersionRequest request) {
        var tutorId = tutorContext.tutorId();
        return toDto(service.cancelLesson(tutorId, id, request.version()));
    }

    @PostMapping("/{id}/complete")
    public LessonDto complete(@PathVariable long id,
                              @Valid @RequestBody VersionRequest request) {
        var tutorId = tutorContext.tutorId();
        return toDto(service.completeLesson(tutorId, id, request.version()));
    }

    private static LessonDto toDto(LessonView view) {
        return new LessonDto(
                view.id(),
                view.studentId(),
                view.studentName(),
                view.startAt(),
                view.endAt(),
                view.status(),
                view.version(),
                view.recurringRuleId(),
                view.sourceInstanceDate(),
                view.topics().stream().map(LessonController::toTopicDto).toList());
    }

    private static TopicDto toTopicDto(LessonTopicSummary topic) {
        return new TopicDto(
                topic.id(),
                topic.courseId(),
                topic.courseTitle(),
                topic.title(),
                topic.position(),
                topic.lessonPosition(),
                topic.completed());
    }

    public record CalendarResponse(long tutorId, String timeZone, int bufferMinutes, List<LessonDto> lessons) {
    }

    public record LessonDto(
            long id,
            long studentId,
            String studentName,
            Instant startAt,
            Instant endAt,
            LessonStatus status,
            int version,
            Long recurringRuleId,
            LocalDate sourceInstanceDate,
            List<TopicDto> topics) {
    }

    public record TopicDto(
            long id,
            Long courseId,
            String courseTitle,
            String title,
            int position,
            short lessonPosition,
            boolean completed) {
    }

    public record CreateLessonRequest(
            @NotNull(message = "Выберите ученика") Long studentId,
            @NotNull(message = "Укажите время начала") OffsetDateTime startAt,
            @NotNull(message = "Укажите время окончания") OffsetDateTime endAt,
            Long courseId,
            Boolean fillUpcomingEmpty) {
    }

    public record RescheduleLessonRequest(
            @NotNull(message = "Укажите версию урока") Integer version,
            @NotNull(message = "Укажите новое время начала") OffsetDateTime startAt,
            @NotNull(message = "Укажите новое время окончания") OffsetDateTime endAt) {
    }

    public record VersionRequest(
            @NotNull(message = "Укажите версию урока") Integer version) {
    }
}
