package com.infsys.preparation.api;

import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.identity.application.TutorContext;
import com.infsys.preparation.application.PreparationService;
import com.infsys.preparation.application.PreparationService.PreparationLessonView;
import com.infsys.schedule.domain.LessonStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/preparation")
public class PreparationController {
    private final PreparationService service;
    private final TutorContext tutorContext;

    public PreparationController(PreparationService service, TutorContext tutorContext) {
        this.service = service;
        this.tutorContext = tutorContext;
    }

    @GetMapping
    public DailyPreparationResponse daily(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        var view = service.getDailyPreparation(tutorContext.tutorId(), date);
        return new DailyPreparationResponse(
                view.date(),
                view.timeZone(),
                view.totalLessons(),
                view.completedChecks(),
                view.totalChecks(),
                view.readinessPercent(),
                view.lessons().stream().map(PreparationController::toDto).toList());
    }

    @PatchMapping("/lessons/{lessonId}")
    public PreparationLessonDto update(@PathVariable long lessonId,
                                       @Valid @RequestBody UpdateChecklistRequest request) {
        var updated = service.updateChecklist(
                tutorContext.tutorId(),
                lessonId,
                request.version(),
                Boolean.TRUE.equals(request.homeworkChecked()),
                Boolean.TRUE.equals(request.materialsReady()),
                Boolean.TRUE.equals(request.linksAttached()),
                Boolean.TRUE.equals(request.homeworkFormulated()));
        return toDto(updated);
    }

    private static PreparationLessonDto toDto(PreparationLessonView view) {
        return new PreparationLessonDto(
                view.id(),
                view.studentId(),
                view.studentName(),
                view.startAt(),
                view.endAt(),
                view.status(),
                view.version(),
                view.homeworkChecked(),
                view.materialsReady(),
                view.linksAttached(),
                view.homeworkFormulated(),
                view.completedCount(),
                view.preparationUpdatedAt(),
                view.topics().stream().map(PreparationController::toTopicDto).toList());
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

    public record DailyPreparationResponse(
            LocalDate date,
            String timeZone,
            int totalLessons,
            int completedChecks,
            int totalChecks,
            int readinessPercent,
            List<PreparationLessonDto> lessons) {
    }

    public record PreparationLessonDto(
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

    public record UpdateChecklistRequest(
            @NotNull(message = "Укажите версию занятия") Integer version,
            @NotNull Boolean homeworkChecked,
            @NotNull Boolean materialsReady,
            @NotNull Boolean linksAttached,
            @NotNull Boolean homeworkFormulated) {
    }
}
