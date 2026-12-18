package com.infsys.workspace.application;

import com.infsys.common.application.ConflictException;
import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.curriculum.persistence.StudentLesson;
import com.infsys.curriculum.persistence.StudentLessonRepository;
import com.infsys.identity.application.TutorLock;
import com.infsys.materials.persistence.LessonMaterial;
import com.infsys.materials.persistence.LessonMaterialRepository;
import com.infsys.schedule.application.LessonApplicationService;
import com.infsys.schedule.application.LessonView;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.schedule.persistence.LessonRepository;
import com.infsys.workspace.persistence.BoardScene;
import com.infsys.workspace.persistence.BoardSceneRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Атомарный обмен содержимым двух запланированных/перенесённых занятий одного ученика:
 * привязанные уроки курсов (и их материалы), прямые материалы занятия, чек-лист подготовки и доска.
 * Временные слоты и привязка к регулярному правилу остаются на своих днях недели.
 */
@Service
public class LessonSwapService {
    private final TutorLock tutorLock;
    private final LessonRepository lessons;
    private final StudentLessonRepository studentLessons;
    private final LessonMaterialRepository lessonMaterials;
    private final BoardSceneRepository boardScenes;
    private final LessonApplicationService lessonApplicationService;
    private final StudentCourseService courseService;

    public LessonSwapService(TutorLock tutorLock,
                           LessonRepository lessons,
                           StudentLessonRepository studentLessons,
                           LessonMaterialRepository lessonMaterials,
                           BoardSceneRepository boardScenes,
                           LessonApplicationService lessonApplicationService,
                           StudentCourseService courseService) {
        this.tutorLock = tutorLock;
        this.lessons = lessons;
        this.studentLessons = studentLessons;
        this.lessonMaterials = lessonMaterials;
        this.boardScenes = boardScenes;
        this.lessonApplicationService = lessonApplicationService;
        this.courseService = courseService;
    }

    @Transactional
    public SwapResult swapLessons(long tutorId,
                                  long sourceLessonId,
                                  long targetLessonId,
                                  Integer sourceVersion,
                                  Integer targetVersion) {
        if (sourceLessonId == targetLessonId) {
            throw new IllegalArgumentException("Выберите два разных занятия для обмена");
        }

        tutorLock.lock(tutorId);

        var source = requireOwnedLesson(tutorId, sourceLessonId);
        var target = requireOwnedLesson(tutorId, targetLessonId);

        if (source.getStudentId() != target.getStudentId()) {
            throw new ConflictException("STUDENT_MISMATCH",
                    "Менять местами можно только занятия одного ученика");
        }
        requireMutableStatus(source);
        requireMutableStatus(target);

        if (sourceVersion != null && !Objects.equals(source.getVersion(), sourceVersion)) {
            throw new ConflictException("VERSION_CONFLICT",
                    "Исходное занятие было изменено. Обновите расписание и повторите попытку.");
        }
        if (targetVersion != null && !Objects.equals(target.getVersion(), targetVersion)) {
            throw new ConflictException("VERSION_CONFLICT",
                    "Целевое занятие было изменено. Обновите расписание и повторите попытку.");
        }

        swapAssignedTopics(source.getId(), target.getId());
        swapLessonMaterials(source.getId(), target.getId());
        swapBoardScenes(source.getId(), target.getId());
        swapPreparationFlags(source, target);

        lessons.saveAllAndFlush(List.of(source, target));
        courseService.syncStudentCourses(tutorId, source.getStudentId());

        return new SwapResult(
                lessonApplicationService.getLessonView(tutorId, source.getId()),
                lessonApplicationService.getLessonView(tutorId, target.getId()));
    }

    private Lesson requireOwnedLesson(long tutorId, long lessonId) {
        return lessons.findByIdAndTutorId(lessonId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Занятие не найдено: " + lessonId));
    }

    private static void requireMutableStatus(Lesson lesson) {
        if (lesson.getStatus() == LessonStatus.COMPLETED || lesson.getStatus() == LessonStatus.CANCELLED) {
            throw new ConflictException("INVALID_STATUS_TRANSITION",
                    "Менять местами можно только запланированные или перенесённые занятия");
        }
    }

    private void swapAssignedTopics(long sourceId, long targetId) {
        var topicsSource = studentLessons.findByLessonIdOrderByLessonPosition(sourceId);
        var topicsTarget = studentLessons.findByLessonIdOrderByLessonPosition(targetId);

        if (topicsSource.stream().anyMatch(StudentLesson::isDone)
                || topicsTarget.stream().anyMatch(StudentLesson::isDone)) {
            throw new ConflictException("LESSON_LOCKED",
                    "Нельзя менять местами занятия, в которых уже есть пройденные уроки курса");
        }

        if (topicsSource.isEmpty() && topicsTarget.isEmpty()) {
            return;
        }

        var all = new ArrayList<StudentLesson>(topicsSource.size() + topicsTarget.size());
        all.addAll(topicsSource);
        all.addAll(topicsTarget);

        // Сначала освобождаем уникальную пару (lesson_id, lesson_position)
        for (var item : all) {
            item.unassignFromLesson();
        }
        studentLessons.saveAllAndFlush(all);

        for (int i = 0; i < topicsSource.size(); i++) {
            topicsSource.get(i).assignToLesson(targetId, (short) i);
        }
        for (int i = 0; i < topicsTarget.size(); i++) {
            topicsTarget.get(i).assignToLesson(sourceId, (short) i);
        }
        studentLessons.saveAllAndFlush(all);
    }

    private void swapLessonMaterials(long sourceId, long targetId) {
        var linksSource = lessonMaterials.findByIdLessonId(sourceId);
        var linksTarget = lessonMaterials.findByIdLessonId(targetId);
        if (linksSource.isEmpty() && linksTarget.isEmpty()) {
            return;
        }

        var materialIdsSource = linksSource.stream().map(link -> link.getId().getMaterialId()).toList();
        var materialIdsTarget = linksTarget.stream().map(link -> link.getId().getMaterialId()).toList();

        var toDelete = new ArrayList<LessonMaterial>(linksSource.size() + linksTarget.size());
        toDelete.addAll(linksSource);
        toDelete.addAll(linksTarget);
        lessonMaterials.deleteAllInBatch(toDelete);
        lessonMaterials.flush();

        var toInsert = new ArrayList<LessonMaterial>(materialIdsSource.size() + materialIdsTarget.size());
        for (long matId : materialIdsSource) {
            toInsert.add(new LessonMaterial(targetId, matId));
        }
        for (long matId : materialIdsTarget) {
            toInsert.add(new LessonMaterial(sourceId, matId));
        }
        lessonMaterials.saveAllAndFlush(toInsert);
    }

    private void swapBoardScenes(long sourceId, long targetId) {
        var boardSource = boardScenes.findById(sourceId).orElse(null);
        var boardTarget = boardScenes.findById(targetId).orElse(null);

        if (boardSource == null && boardTarget == null) {
            return;
        }
        if (boardSource != null && boardTarget != null) {
            var sceneA = boardSource.getSceneData();
            var sceneB = boardTarget.getSceneData();
            boardSource.setSceneData(sceneB);
            boardTarget.setSceneData(sceneA);
            boardScenes.saveAllAndFlush(List.of(boardSource, boardTarget));
            return;
        }
        if (boardSource != null) {
            var sceneA = boardSource.getSceneData();
            boardScenes.delete(boardSource);
            boardScenes.flush();
            boardScenes.saveAndFlush(new BoardScene(targetId, sceneA));
        } else {
            var sceneB = boardTarget.getSceneData();
            boardScenes.delete(boardTarget);
            boardScenes.flush();
            boardScenes.saveAndFlush(new BoardScene(sourceId, sceneB));
        }
    }

    private static void swapPreparationFlags(Lesson source, Lesson target) {
        boolean hwCheckedA = source.isHomeworkChecked();
        boolean matReadyA = source.isMaterialsReady();
        boolean linksA = source.isLinksAttached();
        boolean hwFormA = source.isHomeworkFormulated();
        var updatedAtA = source.getPreparationUpdatedAt();

        source.updatePreparation(
                target.isHomeworkChecked(),
                target.isMaterialsReady(),
                target.isLinksAttached(),
                target.isHomeworkFormulated(),
                target.getPreparationUpdatedAt());
        target.updatePreparation(hwCheckedA, matReadyA, linksA, hwFormA, updatedAtA);
    }

    public record SwapResult(LessonView source, LessonView target) {
    }
}
