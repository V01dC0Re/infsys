package com.infsys.curriculum.api;

import com.infsys.curriculum.application.CourseTemplateService;
import com.infsys.curriculum.application.CourseTemplateView;
import com.infsys.identity.application.TutorContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/templates")
public class CourseTemplateController {
    private final CourseTemplateService service;
    private final TutorContext tutorContext;

    public CourseTemplateController(CourseTemplateService service, TutorContext tutorContext) {
        this.service = service;
        this.tutorContext = tutorContext;
    }

    @GetMapping
    public TemplatesResponse list() {
        var templates = service.listTemplates(tutorContext.tutorId()).stream()
                .map(CourseTemplateController::toDto)
                .toList();
        return new TemplatesResponse(templates);
    }

    @GetMapping("/{id}")
    public TemplateDto get(@PathVariable long id) {
        return toDto(service.getTemplate(tutorContext.tutorId(), id));
    }

    @PostMapping
    public ResponseEntity<TemplateDto> create(@Valid @RequestBody SaveTemplateRequest request) {
        var created = service.createTemplate(tutorContext.tutorId(), request.title(), request.description());
        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(created));
    }

    @PutMapping("/{id}")
    public TemplateDto update(@PathVariable long id,
                              @Valid @RequestBody SaveTemplateRequest request) {
        return toDto(service.updateTemplate(tutorContext.tutorId(), id, request.title(), request.description()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        service.deleteTemplate(tutorContext.tutorId(), id);
    }

    @PostMapping("/{id}/topics")
    public ResponseEntity<TemplateDto> addTopic(@PathVariable long id,
                                                @Valid @RequestBody SaveTopicRequest request) {
        var updated = service.addTopic(
                tutorContext.tutorId(),
                id,
                request.title(),
                request.description(),
                request.durationMinutes());
        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(updated));
    }

    @PutMapping("/{id}/topics/{topicId}")
    public TemplateDto updateTopic(@PathVariable long id,
                                   @PathVariable long topicId,
                                   @Valid @RequestBody SaveTopicRequest request) {
        return toDto(service.updateTopic(
                tutorContext.tutorId(),
                id,
                topicId,
                request.title(),
                request.description(),
                request.durationMinutes()));
    }

    @DeleteMapping("/{id}/topics/{topicId}")
    public TemplateDto deleteTopic(@PathVariable long id, @PathVariable long topicId) {
        return toDto(service.deleteTopic(tutorContext.tutorId(), id, topicId));
    }

    @PutMapping("/{id}/topics/order")
    public TemplateDto reorderTopics(@PathVariable long id,
                                     @Valid @RequestBody ReorderTopicsRequest request) {
        return toDto(service.reorderTopics(tutorContext.tutorId(), id, request.topicIds()));
    }

    private static TemplateDto toDto(CourseTemplateView view) {
        var topics = view.topics().stream()
                .map(t -> new TemplateTopicDto(t.id(), t.position(), t.title(), t.description(), t.durationMinutes()))
                .toList();
        return new TemplateDto(view.id(), view.title(), view.description(), topics);
    }

    public record TemplatesResponse(List<TemplateDto> templates) {
    }

    public record TemplateDto(long id, String title, String description, List<TemplateTopicDto> topics) {
    }

    public record TemplateTopicDto(long id, int position, String title, String description, Integer durationMinutes) {
    }

    public record SaveTemplateRequest(
            @NotBlank(message = "Укажите название шаблона")
            @Size(max = 200, message = "Название не длиннее 200 символов")
            String title,
            @Size(max = 2000, message = "Описание не длиннее 2000 символов")
            String description) {
    }

    public record SaveTopicRequest(
            @NotBlank(message = "Укажите название темы")
            @Size(max = 200, message = "Название темы не длиннее 200 символов")
            String title,
            @Size(max = 2000, message = "Описание не длиннее 2000 символов")
            String description,
            @Positive(message = "Длительность темы должна быть положительной")
            Integer durationMinutes) {
    }

    public record ReorderTopicsRequest(
            @NotNull(message = "Передайте список тем")
            List<Long> topicIds) {
    }
}
