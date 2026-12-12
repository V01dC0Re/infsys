package com.infsys.curriculum;

import com.infsys.curriculum.application.CourseTemplateService;
import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.LessonTopicsQueryService;
import com.infsys.curriculum.application.StudyPlanService;
import com.infsys.curriculum.domain.TopicPriority;
import com.infsys.identity.application.TutorLock;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.schedule.application.LessonApplicationService;
import com.infsys.schedule.application.LessonSummaryQueryService;
import com.infsys.schedule.application.ScheduleService;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.LessonCancellation;
import com.infsys.students.application.StudentService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = {
        "spring.datasource.url=${PERSISTENCE_TEST_DB_URL}",
        "spring.datasource.username=${PERSISTENCE_TEST_DB_USERNAME:infsys}",
        "spring.datasource.password=${PERSISTENCE_TEST_DB_PASSWORD:infsys}"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "PERSISTENCE_TEST_DB_URL", matches = "jdbc:postgresql:.+")
@Import({
        StudentService.class,
        CourseTemplateService.class,
        StudyPlanService.class,
        ScheduleService.class,
        TutorLock.class,
        LessonApplicationService.class,
        LessonCancellation.class,
        LessonTopicsQueryService.class,
        LessonSummaryQueryService.class
})
class CurriculumIntegrationTest {

    @Autowired private EntityManager entityManager;
    @Autowired private UserAccountRepository accounts;
    @Autowired private StudentService studentService;
    @Autowired private CourseTemplateService templateService;
    @Autowired private StudyPlanService planService;
    @Autowired private LessonApplicationService lessonService;

    @Test
    void executesTemplatesPlansReorderingPairingAndCascadeCancelAgainstPostgres() {
        var tutorId = accounts.save(new UserAccount(UUID.randomUUID() + "@example.test", "hash")).getId();
        var student = studentService.createStudent(tutorId, "Алиса", "Соколова",
                "ЕГЭ профиль", "https://miro.com/app/board/alice");
        assertThat(student.boardUrl()).isEqualTo("https://miro.com/app/board/alice");

        var template = templateService.createTemplate(tutorId, "Математика ЕГЭ", "База и профиль");
        template = templateService.addTopic(tutorId, template.id(), "Логарифмы", "Свойства", 60);
        template = templateService.addTopic(tutorId, template.id(), "Производная", "Геометрический смысл", 60);
        assertThat(template.description()).isEqualTo("База и профиль");

        var plan = planService.createPlan(tutorId, student.id(), template.id(), "План Алисы");
        assertThat(plan.title()).isEqualTo("План Алисы");
        assertThat(plan.items()).hasSize(2);

        // Добавляем авторскую тему, меняем приоритет и переставляем порядок тем в БД с UNIQUE DEFERRABLE
        plan = planService.addItem(tutorId, plan.id(), "Повторение тригонометрии", "Синус и косинус", TopicPriority.HIGH);
        var id0 = plan.items().get(0).id();
        var id1 = plan.items().get(1).id();
        var id2 = plan.items().get(2).id();
        plan = planService.reorderItems(tutorId, plan.id(), List.of(id2, id0, id1));
        assertThat(plan.items()).extracting(i -> i.id()).containsExactly(id2, id0, id1);
        assertThat(plan.items().get(0).priority()).isEqualTo(TopicPriority.HIGH);

        // Создаём 2 урока и спариваем первые 2 темы (id2 + id0) на 1-й урок
        var day1 = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.DAYS);
        var day2 = day1.plus(1, ChronoUnit.DAYS);
        var lesson1 = lessonService.createLesson(tutorId, student.id(), day1, day1.plus(1, ChronoUnit.HOURS));
        var lesson2 = lessonService.createLesson(tutorId, student.id(), day2, day2.plus(1, ChronoUnit.HOURS));

        plan = planService.pairAdjacentTopicsOnLesson(tutorId, plan.id(), id2, lesson1.id());
        entityManager.flush();
        entityManager.clear();

        // Отменяем 1-й урок: спаренная пара тем (id2, id0) должна целиком сдвинуться на 2-й урок
        var cancelled = lessonService.cancelLesson(tutorId, lesson1.id(), lesson1.version());
        assertThat(cancelled.status()).isEqualTo(LessonStatus.CANCELLED);
        assertThat(cancelled.topics()).isEmpty();

        var calendar = lessonService.getCalendar(
                tutorId, day1.minus(1, ChronoUnit.HOURS), day2.plus(2, ChronoUnit.HOURS), false);
        assertThat(calendar.lessons()).hasSize(1);
        assertThat(calendar.lessons().get(0).id()).isEqualTo(lesson2.id());
        assertThat(calendar.lessons().get(0).studentBoardUrl()).isEqualTo("https://miro.com/app/board/alice");
        assertThat(calendar.lessons().get(0).topics())
                .extracting(LessonTopicSummary::title)
                .containsExactly("Повторение тригонометрии", "Логарифмы");
    }

    /**
     * Отмена урока переносит только незавершённые темы. Если завершена тема
     * в позиции 0, оставшаяся раньше переезжала одна, сохраняя lesson_position = 1.
     * Следующее назначение второй темы на этот урок падало на
     * uq_plan_items_lesson_position. Здесь проверяем, что после отмены
     * позиции плотные и назначение второй темы проходит.
     */
    @Test
    void compactLessonPositionsAfterCancellingPartiallyCompletedLesson() {
        var tutorId = accounts.save(new UserAccount(UUID.randomUUID() + "@example.test", "hash")).getId();
        var student = studentService.createStudent(tutorId, "Борис", "Ким", null, null);

        var plan = planService.createPlan(tutorId, student.id(), null, "План Бориса");
        plan = planService.addItem(tutorId, plan.id(), "Тема A", null, TopicPriority.STANDARD);
        plan = planService.addItem(tutorId, plan.id(), "Тема B", null, TopicPriority.STANDARD);
        plan = planService.addItem(tutorId, plan.id(), "Тема C", null, TopicPriority.STANDARD);
        var idA = plan.items().get(0).id();
        var idB = plan.items().get(1).id();
        var idC = plan.items().get(2).id();

        var day1 = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.DAYS);
        var day2 = day1.plus(1, ChronoUnit.DAYS);
        var lesson1 = lessonService.createLesson(tutorId, student.id(), day1, day1.plus(1, ChronoUnit.HOURS));
        var lesson2 = lessonService.createLesson(tutorId, student.id(), day2, day2.plus(1, ChronoUnit.HOURS));

        // Спариваем A и B на первом уроке, затем отмечаем A завершённой.
        plan = planService.pairAdjacentTopicsOnLesson(tutorId, plan.id(), idA, lesson1.id());
        plan = planService.updateItem(tutorId, plan.id(), idA, "Тема A", null, TopicPriority.STANDARD, true);
        entityManager.flush();
        entityManager.clear();

        lessonService.cancelLesson(tutorId, lesson1.id(), lesson1.version());
        entityManager.flush();
        entityManager.clear();

        // Незавершённая B должна переехать на второй урок с позицией 0.
        var movedItem = planService.getStudentCurriculum(tutorId, student.id()).plans().stream()
                .flatMap(p -> p.items().stream())
                .filter(item -> item.id() == idB)
                .findFirst()
                .orElseThrow();
        assertThat(movedItem.lessonId()).isEqualTo(lesson2.id());
        assertThat(movedItem.lessonPosition()).isZero();

        // И на этот урок должно спокойно назначаться второе место.
        planService.assignSingleTopicToLesson(tutorId, plan.id(), idC, lesson2.id());
        entityManager.flush();
        entityManager.clear();

        var lesson2Topics = lessonService.getCalendar(
                        tutorId, day2.minus(1, ChronoUnit.HOURS), day2.plus(2, ChronoUnit.HOURS), false)
                .lessons().get(0).topics();
        assertThat(lesson2Topics).extracting(LessonTopicSummary::title).containsExactly("Тема B", "Тема C");
    }
}
