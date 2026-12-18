package com.infsys.workspace.application;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.infsys.common.application.ConflictException;
import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.materials.application.MaterialService;
import com.infsys.materials.application.MaterialView.WorkspaceMaterialView;
import com.infsys.schedule.application.LessonSummaryQueryService;
import com.infsys.schedule.application.SchedulePreparationAdapter;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.students.application.StudentService;
import com.infsys.workspace.persistence.BoardScene;
import com.infsys.workspace.persistence.BoardSceneRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

@Service
public class WorkspaceService {
    private final SchedulePreparationAdapter scheduleAdapter;
    private final LessonSummaryQueryService lessonQueryService;
    private final StudentService studentService;
    private final StudentCourseService courseService;
    private final MaterialService materialService;
    private final BoardSceneRepository boardScenes;

    public WorkspaceService(SchedulePreparationAdapter scheduleAdapter,
                            LessonSummaryQueryService lessonQueryService,
                            StudentService studentService,
                            StudentCourseService courseService,
                            MaterialService materialService,
                            BoardSceneRepository boardScenes) {
        this.scheduleAdapter = scheduleAdapter;
        this.lessonQueryService = lessonQueryService;
        this.studentService = studentService;
        this.courseService = courseService;
        this.materialService = materialService;
        this.boardScenes = boardScenes;
    }

    @Transactional(readOnly = true)
    public WorkspaceView getWorkspace(long tutorId, long lessonId) {
        var lesson = scheduleAdapter.findOwnedLesson(tutorId, lessonId);
        var student = studentService.requireOwned(tutorId, lesson.getStudentId());
        var topics = courseService.findTopicsForClass(lessonId);
        var topicIds = topics.stream().map(LessonTopicSummary::id).toList();
        var materials = materialService.getMaterialsForLessonWorkspace(tutorId, lessonId, topicIds);

        var scene = boardScenes.findById(lessonId).orElse(null);
        Integer boardVersion = scene != null ? scene.getVersion() : null;
        JsonNode sceneData = scene != null ? scene.getSceneData() : emptyScene();

        return new WorkspaceView(
                lesson.getId(),
                lesson.getStudentId(),
                student.displayName(),
                lesson.getStartAt(),
                lesson.getEndAt(),
                lesson.getStatus(),
                lesson.getVersion() != null ? lesson.getVersion() : 0,
                lesson.isHomeworkChecked(),
                lesson.isMaterialsReady(),
                lesson.isLinksAttached(),
                lesson.isHomeworkFormulated(),
                topics,
                materials,
                boardVersion,
                sceneData);
    }

    @Transactional
    public BoardSceneView saveBoard(long tutorId, long lessonId, Integer expectedVersion, JsonNode sceneData) {
        lessonQueryService.requireOwned(tutorId, lessonId);
        if (sceneData == null || !sceneData.isObject()) {
            throw new IllegalArgumentException("Содержимое сцены доски должно быть JSON-объектом");
        }
        var existing = boardScenes.findById(lessonId).orElse(null);
        if (existing == null) {
            if (expectedVersion != null && expectedVersion != 0) {
                throw new ConflictException("VERSION_CONFLICT",
                        "Доска уже была сохранена. Обновите рабочее место и повторите попытку.");
            }
            var saved = boardScenes.saveAndFlush(new BoardScene(lessonId, sceneData));
            return new BoardSceneView(saved.getLessonId(), saved.getVersion(), saved.getSceneData());
        }

        if (!Objects.equals(existing.getVersion(), expectedVersion)) {
            throw new ConflictException("VERSION_CONFLICT",
                    "Сцена доски была изменена в другой вкладке. Обновите данные перед сохранением.");
        }
        existing.setSceneData(sceneData);
        var saved = boardScenes.saveAndFlush(existing);
        return new BoardSceneView(saved.getLessonId(), saved.getVersion(), saved.getSceneData());
    }

    private static JsonNode emptyScene() {
        var root = JsonNodeFactory.instance.objectNode();
        root.putArray("elements");
        root.putObject("appState");
        root.putObject("files");
        return root;
    }

    public record WorkspaceView(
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
            List<LessonTopicSummary> topics,
            List<WorkspaceMaterialView> materials,
            Integer boardVersion,
            JsonNode sceneData) {
    }

    public record BoardSceneView(long lessonId, Integer version, JsonNode sceneData) {
    }
}
