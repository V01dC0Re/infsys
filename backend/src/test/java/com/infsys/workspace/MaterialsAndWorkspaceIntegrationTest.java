package com.infsys.workspace;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.infsys.common.application.ConflictException;
import com.infsys.curriculum.application.CourseTemplateService;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.identity.application.TutorLock;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.materials.application.MaterialCleanupRunner;
import com.infsys.materials.application.MaterialPersistenceTx;
import com.infsys.materials.application.MaterialService;
import com.infsys.materials.persistence.LocalMaterialStorage;
import com.infsys.preparation.application.PreparationService;
import com.infsys.schedule.application.LessonApplicationService;
import com.infsys.schedule.application.LessonSummaryQueryService;
import com.infsys.schedule.application.SchedulePreparationAdapter;
import com.infsys.schedule.application.ScheduleService;
import com.infsys.schedule.persistence.LessonCancellation;
import com.infsys.students.application.StudentService;
import com.infsys.workspace.application.LessonSwapService;
import com.infsys.workspace.application.WorkspaceService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = {
        "spring.datasource.url=${PERSISTENCE_TEST_DB_URL}",
        "spring.datasource.username=${PERSISTENCE_TEST_DB_USERNAME:infsys}",
        "spring.datasource.password=${PERSISTENCE_TEST_DB_PASSWORD:infsys}",
        "app.materials.storage-dir=${java.io.tmpdir}/infsys-test-materials",
        "app.materials.quota-bytes=200"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "PERSISTENCE_TEST_DB_URL", matches = "jdbc:postgresql:.+")
@Import({
        TutorLock.class,
        StudentService.class,
        ScheduleService.class,
        LessonApplicationService.class,
        LessonCancellation.class,
        LessonSummaryQueryService.class,
        SchedulePreparationAdapter.class,
        CourseTemplateService.class,
        StudentCourseService.class,
        PreparationService.class,
        LocalMaterialStorage.class,
        MaterialPersistenceTx.class,
        MaterialService.class,
        MaterialCleanupRunner.class,
        WorkspaceService.class,
        LessonSwapService.class
})
class MaterialsAndWorkspaceIntegrationTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Moscow");

    @Autowired private EntityManager entityManager;
    @Autowired private UserAccountRepository accounts;
    @Autowired private StudentService studentService;
    @Autowired private LessonApplicationService lessonService;
    @Autowired private StudentCourseService courseService;
    @Autowired private PreparationService preparationService;
    @Autowired private MaterialService materialService;
    @Autowired private WorkspaceService workspaceService;
    @Autowired private LessonSwapService lessonSwapService;

    @Test
    void exercisesPreparationMaterialsAndBoardSceneWithPostgres() {
        var tutorId = accounts.save(new UserAccount(UUID.randomUUID() + "@example.test", "hash")).getId();
        var student = studentService.createStudent(tutorId, "Мария", null, null);
        var course = courseService.createCourse(tutorId, student.id(), null, "Физика");
        var updatedCourse = courseService.addOwnLesson(tutorId, course.id(), "Кинематика", "Ускорение");
        var courseLesson = updatedCourse.lessons().get(0);

        var start = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.DAYS);
        var scheduled = lessonService.createLesson(tutorId, student.id(), start, start.plus(1, ChronoUnit.HOURS));
        courseService.assignClassTopics(tutorId, scheduled.id(), List.of(courseLesson.id()));

        var date = LocalDate.ofInstant(start, ZONE);
        var prepBefore = preparationService.getDailyPreparation(tutorId, date);
        assertThat(prepBefore.totalLessons()).isEqualTo(1);
        assertThat(prepBefore.readinessPercent()).isZero();

        var prepAfter = preparationService.updateChecklist(
                tutorId, scheduled.id(), scheduled.version(), true, true, false, false);
        assertThat(prepAfter.completedCount()).isEqualTo(2);

        byte[] docBytes = "задача по кинематике".getBytes(StandardCharsets.UTF_8);
        var mat = materialService.upload(
                tutorId, "kinematics.txt", "text/plain", docBytes.length, new ByteArrayInputStream(docBytes));
        materialService.attachToLesson(tutorId, mat.id(), scheduled.id());
        materialService.attachToCourseLesson(tutorId, mat.id(), courseLesson.id());

        var scene = JsonNodeFactory.instance.objectNode();
        scene.putArray("elements").addObject().put("id", "el-1").put("type", "rectangle");
        scene.putObject("appState").put("viewBackgroundColor", "#ffffff");
        scene.putObject("files");

        var savedBoard = workspaceService.saveBoard(tutorId, scheduled.id(), null, scene);
        assertThat(savedBoard.version()).isZero();
        entityManager.flush();
        entityManager.clear();

        var workspace = workspaceService.getWorkspace(tutorId, scheduled.id());
        assertThat(workspace.homeworkChecked()).isTrue();
        assertThat(workspace.materialsReady()).isTrue();
        assertThat(workspace.materials()).hasSize(1);
        assertThat(workspace.materials().get(0).sources()).containsExactly("LESSON", "COURSE_LESSON");
        assertThat(workspace.boardVersion()).isZero();
        assertThat(workspace.sceneData().path("elements")).hasSize(1);

        // Удаление материала освобождает квоту и чистит ссылки
        materialService.deleteMaterial(tutorId, mat.id());
        assertThat(materialService.listLibrary(tutorId).usedBytes()).isZero();
    }

    @Test
    void rejectsUploadExceedingQuotaAgainstPostgres() {
        var tutorId = accounts.save(new UserAccount(UUID.randomUUID() + "@example.test", "hash")).getId();
        byte[] first = new byte[50];
        var mat = materialService.upload(tutorId, "small.bin", "application/octet-stream",
                first.length, new ByteArrayInputStream(first));
        assertThat(materialService.listLibrary(tutorId).usedBytes()).isEqualTo(50);

        byte[] tooBig = new byte[160];
        assertThatThrownBy(() -> materialService.upload(
                tutorId, "huge.bin", "application/octet-stream", tooBig.length, new ByteArrayInputStream(tooBig)))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("QUOTA_EXCEEDED");
    }

    @Test
    void swapsTwoLessonsWithTopicsMaterialsBoardAndChecklist() {
        var tutorId = accounts.save(new UserAccount(UUID.randomUUID() + "@example.test", "hash")).getId();
        var student = studentService.createStudent(tutorId, "Олег", null, null);

        var algebra = courseService.createCourse(tutorId, student.id(), null, "Алгебра");
        var algebraTopicId = courseService.addOwnLesson(tutorId, algebra.id(), "Логарифмы", null).lessons().get(0).id();

        var geometry = courseService.createCourse(tutorId, student.id(), null, "Геометрия");
        var geometryTopicId = courseService.addOwnLesson(tutorId, geometry.id(), "Векторы", null).lessons().get(0).id();

        var tueStart = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(2, ChronoUnit.DAYS);
        var thuStart = tueStart.plus(2, ChronoUnit.DAYS);
        var tue = lessonService.createLesson(tutorId, student.id(), tueStart, tueStart.plus(1, ChronoUnit.HOURS));
        var thu = lessonService.createLesson(tutorId, student.id(), thuStart, thuStart.plus(1, ChronoUnit.HOURS));

        courseService.assignClassTopics(tutorId, tue.id(), List.of(algebraTopicId));
        courseService.assignClassTopics(tutorId, thu.id(), List.of(geometryTopicId));

        var matAlg = materialService.upload(tutorId, "alg.txt", "text/plain", 4,
                new ByteArrayInputStream("alg!".getBytes(StandardCharsets.UTF_8)));
        var matGeom = materialService.upload(tutorId, "geom.txt", "text/plain", 4,
                new ByteArrayInputStream("geom".getBytes(StandardCharsets.UTF_8)));
        materialService.attachToLesson(tutorId, matAlg.id(), tue.id());
        materialService.attachToLesson(tutorId, matGeom.id(), thu.id());

        var boardAlg = JsonNodeFactory.instance.objectNode();
        boardAlg.putArray("elements").addObject().put("id", "alg-shape");
        workspaceService.saveBoard(tutorId, tue.id(), null, boardAlg);

        preparationService.updateChecklist(tutorId, tue.id(), tue.version(), true, true, false, false);
        entityManager.flush();
        entityManager.clear();

        lessonSwapService.swapLessons(tutorId, tue.id(), thu.id(), null, null);
        entityManager.flush();
        entityManager.clear();

        var wsTue = workspaceService.getWorkspace(tutorId, tue.id());
        var wsThu = workspaceService.getWorkspace(tutorId, thu.id());

        // Время осталось прежним, а содержимое полностью поменялось местами
        assertThat(wsTue.startAt()).isEqualTo(tueStart);
        assertThat(wsThu.startAt()).isEqualTo(thuStart);

        assertThat(wsTue.topics()).extracting(t -> t.title()).containsExactly("Векторы");
        assertThat(wsTue.topics()).extracting(t -> t.courseTitle()).containsExactly("Геометрия");
        assertThat(wsTue.materials()).extracting(m -> m.originalName()).containsExactly("geom.txt");
        assertThat(wsTue.sceneData().path("elements")).isEmpty();
        assertThat(wsTue.homeworkChecked()).isFalse();

        assertThat(wsThu.topics()).extracting(t -> t.title()).containsExactly("Логарифмы");
        assertThat(wsThu.topics()).extracting(t -> t.courseTitle()).containsExactly("Алгебра");
        assertThat(wsThu.materials()).extracting(m -> m.originalName()).containsExactly("alg.txt");
        assertThat(wsThu.sceneData().path("elements")).hasSize(1);
        assertThat(wsThu.homeworkChecked()).isTrue();
        assertThat(wsThu.materialsReady()).isTrue();
    }
}
