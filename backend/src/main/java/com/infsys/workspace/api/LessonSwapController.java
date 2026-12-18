package com.infsys.workspace.api;

import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.identity.application.TutorContext;
import com.infsys.schedule.application.LessonView;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.workspace.application.LessonSwapService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/v1/lessons")
public class LessonSwapController {
    private final LessonSwapService service;
    private final TutorContext tutorContext;

    public LessonSwapController(LessonSwapService service, TutorContext tutorContext) {
        this.service = service;
        this.tutorContext = tutorContext;
    }

    @PostMapping("/{lessonId}/swap")
    public SwapLessonsResponse swap(@PathVariable long lessonId,
                                    @Valid @RequestBody SwapLessonsRequest request) {
        var result = service.swapLessons(
                tutorContext.tutorId(),
                lessonId,
                request.targetLessonId(),
                request.version(),
                request.targetVersion());
        return new SwapLessonsResponse(toDto(result.source()), toDto(result.target()));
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
                view.topics().stream().map(LessonSwapController::toTopicDto).toList());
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

    public record SwapLessonsRequest(
            @NotNull(message = "Укажите занятие для обмена") Long targetLessonId,
            Integer version,
            Integer targetVersion) {
    }

    public record SwapLessonsResponse(LessonDto source, LessonDto target) {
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
}
