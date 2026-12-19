package com.infsys.curriculum.api;

import com.infsys.curriculum.application.CourseTemplateService;
import com.infsys.curriculum.application.CourseTemplateView;
import com.infsys.curriculum.application.MaterialBriefView;
import com.infsys.identity.application.TutorContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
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

    @PostMapping("/{id}/lessons")
    public ResponseEntity<TemplateDto> addLesson(@PathVariable long id,
                                                 @Valid @RequestBody SaveLessonRequest request) {
        var updated = service.addLesson(
                tutorContext.tutorId(),
                id,
                request.title(),
                request.description());
        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(updated));
    }

    @PutMapping("/{id}/lessons/{lessonId}")
    public TemplateDto updateLesson(@PathVariable long id,
                                    @PathVariable long lessonId,
                                    @Valid @RequestBody SaveLessonRequest request) {
        return toDto(service.updateLesson(
                tutorContext.tutorId(),
                id,
                lessonId,
                request.title(),
                request.description()));
    }

    /** «Удаление» урока шаблона — архивация: строки учеников остаются. */
    @DeleteMapping("/{id}/lessons/{lessonId}")
    public TemplateDto archiveLesson(@PathVariable long id, @PathVariable long lessonId) {
        return toDto(service.archiveLesson(tutorContext.tutorId(), id, lessonId));
    }

    @PostMapping("/{id}/lessons/{lessonId}/restore")
    public TemplateDto restoreLesson(@PathVariable long id, @PathVariable long lessonId) {
        return toDto(service.restoreLesson(tutorContext.tutorId(), id, lessonId));
    }

    /** Материалы курса-шаблона: прикрепить и открепить файл библиотеки. */
    @PostMapping("/{id}/materials/{materialId}")
    public TemplateDto attachMaterial(@PathVariable long id, @PathVariable long materialId) {
        return toDto(service.attachMaterial(tutorContext.tutorId(), id, materialId));
    }

    @DeleteMapping("/{id}/materials/{materialId}")
    public TemplateDto detachMaterial(@PathVariable long id, @PathVariable long materialId) {
        return toDto(service.detachMaterial(tutorContext.tutorId(), id, materialId));
    }

    /** Материалы урока шаблона. */
    @PostMapping("/{id}/lessons/{lessonId}/materials/{materialId}")
    public TemplateDto attachLessonMaterial(@PathVariable long id,
                                            @PathVariable long lessonId,
                                            @PathVariable long materialId) {
        return toDto(service.attachLessonMaterial(tutorContext.tutorId(), id, lessonId, materialId));
    }

    @DeleteMapping("/{id}/lessons/{lessonId}/materials/{materialId}")
    public TemplateDto detachLessonMaterial(@PathVariable long id,
                                            @PathVariable long lessonId,
                                            @PathVariable long materialId) {
        return toDto(service.detachLessonMaterial(tutorContext.tutorId(), id, lessonId, materialId));
    }

    @PutMapping("/{id}/lessons/order")
    public TemplateDto reorderLessons(@PathVariable long id,
                                      @Valid @RequestBody ReorderLessonsRequest request) {
        return toDto(service.reorderLessons(tutorContext.tutorId(), id, request.lessonIds()));
    }

    private static TemplateDto toDto(CourseTemplateView view) {
        var lessons = view.lessons().stream()
                .map(l -> new TemplateLessonDto(
                        l.id(), l.position(), l.title(), l.description(), l.archived(),
                        l.materials().stream().map(CourseTemplateController::toMaterialDto).toList()))
                .toList();
        return new TemplateDto(
                view.id(), view.title(), view.description(),
                view.materials().stream().map(CourseTemplateController::toMaterialDto).toList(),
                lessons);
    }

    static CourseMaterialDto toMaterialDto(MaterialBriefView material) {
        return new CourseMaterialDto(
                material.id(),
                material.originalName(),
                material.mimeType(),
                material.sizeBytes(),
                material.previewable(),
                material.inherited());
    }

    public record TemplatesResponse(List<TemplateDto> templates) {
    }

    public record TemplateDto(
            long id,
            String title,
            String description,
            List<CourseMaterialDto> materials,
            List<TemplateLessonDto> lessons) {
    }

    public record CourseMaterialDto(
            long id,
            String originalName,
            String mimeType,
            long sizeBytes,
            boolean previewable,
            boolean inherited) {
    }

    public record TemplateLessonDto(
            long id,
            int position,
            String title,
            String description,
            boolean archived,
            List<CourseMaterialDto> materials) {
    }

    public record SaveTemplateRequest(
            @NotBlank(message = "Укажите название шаблона")
            @Size(max = 200, message = "Название не длиннее 200 символов")
            String title,
            @Size(max = 2000, message = "Описание не длиннее 2000 символов")
            String description) {
    }

    public record SaveLessonRequest(
            @NotBlank(message = "Укажите название урока")
            @Size(max = 200, message = "Название урока не длиннее 200 символов")
            String title,
            @Size(max = 2000, message = "Описание урока не длиннее 2000 символов")
            String description) {
    }

    public record ReorderLessonsRequest(
            @NotNull(message = "Передайте список уроков")
            List<Long> lessonIds) {
    }
}
