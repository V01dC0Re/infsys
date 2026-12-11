package com.infsys.curriculum.api;

import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.StudyPlanService;
import com.infsys.curriculum.application.StudyPlanView;
import com.infsys.curriculum.application.StudyPlanView.PlanItemView;
import com.infsys.curriculum.domain.TopicPriority;
import com.infsys.identity.application.TutorContext;
import com.infsys.schedule.application.LessonSummaryQueryService.LessonBrief;
import com.infsys.schedule.domain.LessonStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class StudyPlanController {
    private final StudyPlanService service;
    private final TutorContext tutorContext;

    public StudyPlanController(StudyPlanService service, TutorContext tutorContext) {
        this.service = service;
        this.tutorContext = tutorContext;
    }

    @GetMapping("/students/{studentId}/plans")
    public StudentCurriculumResponse getStudentCurriculum(@PathVariable long studentId) {
        var curriculum = service.getStudentCurriculum(tutorContext.tutorId(), studentId);
        return new StudentCurriculumResponse(
                curriculum.studentId(),
                curriculum.plans().stream().map(StudyPlanController::toPlanDto).toList(),
                curriculum.upcomingLessons().stream().map(StudyPlanController::toLessonBriefDto).toList());
    }

    @PostMapping("/students/{studentId}/plans")
    public ResponseEntity<StudyPlanDto> createPlan(@PathVariable long studentId,
                                                   @Valid @RequestBody CreatePlanRequest request) {
        var created = service.createPlan(tutorContext.tutorId(), studentId, request.templateId(), request.title());
        return ResponseEntity.status(HttpStatus.CREATED).body(toPlanDto(created));
    }

    @PatchMapping("/plans/{planId}")
    public StudyPlanDto updatePlan(@PathVariable long planId,
                                   @Valid @RequestBody UpdatePlanRequest request) {
        return toPlanDto(service.updatePlan(tutorContext.tutorId(), planId, request.title()));
    }

    @DeleteMapping("/plans/{planId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deletePlan(@PathVariable long planId) {
        service.deletePlan(tutorContext.tutorId(), planId);
    }

    @PostMapping("/plans/{planId}/items")
    public ResponseEntity<StudyPlanDto> addItem(@PathVariable long planId,
                                                @Valid @RequestBody SavePlanItemRequest request) {
        var updated = service.addItem(
                tutorContext.tutorId(),
                planId,
                request.title(),
                request.description(),
                request.priority());
        return ResponseEntity.status(HttpStatus.CREATED).body(toPlanDto(updated));
    }

    @PutMapping("/plans/{planId}/items/{itemId}")
    public StudyPlanDto updateItem(@PathVariable long planId,
                                   @PathVariable long itemId,
                                   @Valid @RequestBody SavePlanItemRequest request) {
        var updated = service.updateItem(
                tutorContext.tutorId(),
                planId,
                itemId,
                request.title(),
                request.description(),
                request.priority(),
                Boolean.TRUE.equals(request.completed()));
        return toPlanDto(updated);
    }

    @DeleteMapping("/plans/{planId}/items/{itemId}")
    public StudyPlanDto deleteItem(@PathVariable long planId, @PathVariable long itemId) {
        return toPlanDto(service.deleteItem(tutorContext.tutorId(), planId, itemId));
    }

    @PutMapping("/plans/{planId}/items/order")
    public StudyPlanDto reorderItems(@PathVariable long planId,
                                     @Valid @RequestBody ReorderItemsRequest request) {
        return toPlanDto(service.reorderItems(tutorContext.tutorId(), planId, request.itemIds()));
    }

    @PostMapping("/plans/{planId}/items/{itemId}/assign")
    public StudyPlanDto assignItem(@PathVariable long planId,
                                   @PathVariable long itemId,
                                   @RequestBody AssignLessonRequest request) {
        return toPlanDto(service.assignSingleTopicToLesson(
                tutorContext.tutorId(), planId, itemId, request.lessonId()));
    }

    @PostMapping("/plans/{planId}/items/{itemId}/pair")
    public StudyPlanDto pairAdjacent(@PathVariable long planId,
                                     @PathVariable long itemId,
                                     @Valid @RequestBody PairLessonRequest request) {
        return toPlanDto(service.pairAdjacentTopicsOnLesson(
                tutorContext.tutorId(), planId, itemId, request.lessonId()));
    }

    @PutMapping("/lessons/{lessonId}/topics")
    public LessonTopicsResponse assignLessonTopics(@PathVariable long lessonId,
                                                   @Valid @RequestBody AssignLessonTopicsRequest request) {
        var topics = service.assignLessonTopics(tutorContext.tutorId(), lessonId, request.itemIds());
        return new LessonTopicsResponse(topics.stream().map(StudyPlanController::toTopicDto).toList());
    }

    private static StudyPlanDto toPlanDto(StudyPlanView view) {
        return new StudyPlanDto(
                view.id(),
                view.studentId(),
                view.templateId(),
                view.title(),
                view.items().stream().map(StudyPlanController::toItemDto).toList());
    }

    private static PlanItemDto toItemDto(PlanItemView item) {
        return new PlanItemDto(
                item.id(),
                item.studyPlanId(),
                item.sourceTopicId(),
                item.position(),
                item.title(),
                item.description(),
                item.priority(),
                item.completed(),
                item.lessonId(),
                item.lessonPosition(),
                item.assignedLesson() != null ? toLessonBriefDto(item.assignedLesson()) : null);
    }

    private static LessonBriefDto toLessonBriefDto(LessonBrief brief) {
        return new LessonBriefDto(brief.id(), brief.startAt(), brief.endAt(), brief.status());
    }

    private static AssignedTopicDto toTopicDto(LessonTopicSummary topic) {
        return new AssignedTopicDto(topic.id(), topic.title(), topic.position(), topic.lessonPosition(), topic.completed());
    }

    public record StudentCurriculumResponse(
            long studentId,
            List<StudyPlanDto> plans,
            List<LessonBriefDto> upcomingLessons) {
    }

    public record StudyPlanDto(
            long id,
            long studentId,
            Long templateId,
            String title,
            List<PlanItemDto> items) {
    }

    public record PlanItemDto(
            long id,
            long studyPlanId,
            Long sourceTopicId,
            int position,
            String title,
            String description,
            TopicPriority priority,
            boolean completed,
            Long lessonId,
            short lessonPosition,
            LessonBriefDto assignedLesson) {
    }

    public record LessonBriefDto(long id, Instant startAt, Instant endAt, LessonStatus status) {
    }

    public record LessonTopicsResponse(List<AssignedTopicDto> topics) {
    }

    public record AssignedTopicDto(long id, String title, int position, short lessonPosition, boolean completed) {
    }

    public record CreatePlanRequest(
            Long templateId,
            @Size(max = 200, message = "Название плана не длиннее 200 символов")
            String title) {
    }

    public record UpdatePlanRequest(
            @NotBlank(message = "Укажите название плана")
            @Size(max = 200, message = "Название плана не длиннее 200 символов")
            String title) {
    }

    public record SavePlanItemRequest(
            @NotBlank(message = "Укажите название темы")
            @Size(max = 200, message = "Название темы не длиннее 200 символов")
            String title,
            @Size(max = 2000, message = "Описание темы не длиннее 2000 символов")
            String description,
            TopicPriority priority,
            Boolean completed) {
    }

    public record ReorderItemsRequest(
            @NotNull(message = "Передайте список тем")
            List<Long> itemIds) {
    }

    public record AssignLessonRequest(Long lessonId) {
    }

    public record PairLessonRequest(@NotNull(message = "Выберите урок") Long lessonId) {
    }

    public record AssignLessonTopicsRequest(@NotNull(message = "Передайте список тем") List<Long> itemIds) {
    }
}
