package com.infsys.workspace.application;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.infsys.common.application.ConflictException;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.materials.application.MaterialService;
import com.infsys.schedule.application.LessonSummaryQueryService;
import com.infsys.schedule.application.LessonSummaryQueryService.LessonBrief;
import com.infsys.schedule.application.SchedulePreparationAdapter;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.students.application.StudentService;
import com.infsys.workspace.persistence.BoardScene;
import com.infsys.workspace.persistence.BoardSceneRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WorkspaceServiceTest {
    private static final long TUTOR_ID = 1L;
    private static final long LESSON_ID = 50L;

    @Mock private SchedulePreparationAdapter scheduleAdapter;
    @Mock private LessonSummaryQueryService lessonQueryService;
    @Mock private StudentService studentService;
    @Mock private StudentCourseService courseService;
    @Mock private MaterialService materialService;
    @Mock private BoardSceneRepository boardScenes;

    private WorkspaceService service;

    @BeforeEach
    void setUp() {
        service = new WorkspaceService(
                scheduleAdapter, lessonQueryService, studentService, courseService, materialService, boardScenes);
    }

    @Test
    void savesNewBoardAndRejectsStaleVersion() {
        when(lessonQueryService.requireOwned(TUTOR_ID, LESSON_ID))
                .thenReturn(new LessonBrief(LESSON_ID, 10L, Instant.now(), Instant.now().plusSeconds(3600),
                        LessonStatus.SCHEDULED));
        when(boardScenes.findById(LESSON_ID)).thenReturn(Optional.empty());
        when(boardScenes.saveAndFlush(any(BoardScene.class))).thenAnswer(inv -> {
            BoardScene scene = inv.getArgument(0);
            ReflectionTestUtils.setField(scene, "version", 0);
            return scene;
        });

        var payload = JsonNodeFactory.instance.objectNode();
        payload.putArray("elements");
        var created = service.saveBoard(TUTOR_ID, LESSON_ID, null, payload);
        assertThat(created.version()).isZero();

        var existing = new BoardScene(LESSON_ID, payload);
        ReflectionTestUtils.setField(existing, "version", 2);
        when(boardScenes.findById(LESSON_ID)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> service.saveBoard(TUTOR_ID, LESSON_ID, 1, payload))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("VERSION_CONFLICT");
    }
}
