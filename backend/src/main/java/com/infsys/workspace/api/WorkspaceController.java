package com.infsys.workspace.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.identity.application.TutorContext;
import com.infsys.materials.application.MaterialView.WorkspaceMaterialView;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.workspace.application.WorkspaceService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/v1/lessons/{lessonId}")
public class WorkspaceController {
    private final WorkspaceService service;
    private final TutorContext tutorContext;

    public WorkspaceController(WorkspaceService service, TutorContext tutorContext) {
        this.service = service;
        this.tutorContext = tutorContext;
    }

    @GetMapping("/workspace")
    public WorkspaceResponse getWorkspace(@PathVariable long lessonId) {
        var view = service.getWorkspace(tutorContext.tutorId(), lessonId);
        return new WorkspaceResponse(
                view.lessonId(),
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
                view.topics().stream().map(WorkspaceController::toTopicDto).toList(),
                view.materials().stream().map(WorkspaceController::toMaterialDto).toList(),
                view.boardVersion(),
                view.sceneData());
    }

    @PutMapping("/board")
    public BoardSceneDto saveBoard(@PathVariable long lessonId,
                                   @Valid @RequestBody SaveBoardRequest request) {
        var saved = service.saveBoard(tutorContext.tutorId(), lessonId, request.version(), request.sceneData());
        return new BoardSceneDto(saved.lessonId(), saved.version(), saved.sceneData());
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

    private static WorkspaceMaterialDto toMaterialDto(WorkspaceMaterialView material) {
        return new WorkspaceMaterialDto(
                material.id(),
                material.originalName(),
                material.mimeType(),
                material.sizeBytes(),
                material.previewable(),
                material.sources());
    }

    public record WorkspaceResponse(
            long lessonId,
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
            List<TopicDto> topics,
            List<WorkspaceMaterialDto> materials,
            Integer boardVersion,
            JsonNode sceneData) {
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

    public record WorkspaceMaterialDto(
            long id,
            String originalName,
            String mimeType,
            long sizeBytes,
            boolean previewable,
            List<String> sources) {
    }

    public record BoardSceneDto(long lessonId, Integer version, JsonNode sceneData) {
    }

    public record SaveBoardRequest(
            Integer version,
            @NotNull(message = "Передайте сцену доски") JsonNode sceneData) {
    }
}
