package com.infsys.schedule;

import com.infsys.curriculum.application.CourseTemplateService;
import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.CourseMaterialService;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.identity.application.TutorLock;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.schedule.application.LessonApplicationService;
import com.infsys.schedule.application.LessonSummaryQueryService;
import com.infsys.schedule.application.RecurringRuleService;
import com.infsys.schedule.application.ScheduleService;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.domain.RecurrenceType;
import com.infsys.schedule.persistence.LessonCancellation;
import com.infsys.schedule.persistence.LessonRepository;
import com.infsys.students.application.StudentService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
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
        TutorLock.class,
        StudentService.class,
        ScheduleService.class,
        LessonApplicationService.class,
        LessonCancellation.class,
        LessonSummaryQueryService.class,
        StudentCourseService.class,
        CourseMaterialService.class,
        CourseTemplateService.class,
        RecurringRuleService.class
})
class RecurringRuleIntegrationTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Moscow");

    @Autowired private EntityManager entityManager;
    @Autowired private UserAccountRepository accounts;
    @Autowired private StudentService studentService;
    @Autowired private RecurringRuleService recurringService;
    @Autowired private StudentCourseService courseService;
    @Autowired private LessonApplicationService lessonService;
    @Autowired private LessonRepository lessonRepository;

    @Test
    void createsRecurringLessonsPreservesRescheduledIdentityAndClearsRuleReferenceOnDelete() {
        var tutorId = accounts.save(new UserAccount(UUID.randomUUID() + "@example.test", "hash")).getId();
        var student = studentService.createStudent(tutorId, "София", "Литвинова", null);

        var startDate = LocalDate.now(ZONE).plusDays(1);
        var endDate = startDate.plusDays(14);
        var result = recurringService.createRule(
                tutorId,
                student.id(),
                (short) startDate.getDayOfWeek().getValue(),
                LocalTime.of(10, 0),
                "Europe/Moscow",
                60,
                startDate,
                endDate);
        assertThat(result.generatedCount()).isEqualTo(3);

        var from = startDate.atStartOfDay(ZONE).toInstant();
        var to = endDate.plusDays(2).atStartOfDay(ZONE).toInstant();
        var calendar = lessonService.getCalendar(tutorId, from, to, false);
        assertThat(calendar.lessons()).hasSize(3);

        // Переносим первый экземпляр на +2 часа — sourceInstanceDate сохраняется
        var first = calendar.lessons().get(0);
        var rescheduled = lessonService.rescheduleLesson(
                tutorId, first.id(), first.version(),
                first.startAt().plus(Duration.ofHours(2)),
                first.endAt().plus(Duration.ofHours(2)));
        assertThat(rescheduled.status()).isEqualTo(LessonStatus.RESCHEDULED);
        assertThat(rescheduled.sourceInstanceDate()).isEqualTo(startDate);

        // Повторное продление не создаёт дубликат за перенесённую дату
        int extra = recurringService.extendRule(tutorId, result.rule().id());
        assertThat(extra).isZero();

        // Удаление правила без отмены сохраняет уроки с recurringRuleId = null (ON DELETE SET NULL)
        recurringService.deleteRule(tutorId, result.rule().id(), false);
        entityManager.flush();
        entityManager.clear();

        var reloaded = lessonRepository.findById(first.id()).orElseThrow();
        assertThat(reloaded.getRecurringRuleId()).isNull();
        assertThat(reloaded.getStatus()).isEqualTo(LessonStatus.RESCHEDULED);
    }

    @Test
    void createsMultiCourseBatchAndInterleavesSameCourseLessonsChronologically() {
        var tutorId = accounts.save(new UserAccount(UUID.randomUUID() + "@example.test", "hash")).getId();
        var student = studentService.createStudent(tutorId, "Артём", "Зимин", null);

        var algebra = courseService.createCourse(tutorId, student.id(), null, "Алгебра");
        algebra = courseService.addOwnLesson(tutorId, algebra.id(), "А1", null);
        algebra = courseService.addOwnLesson(tutorId, algebra.id(), "А2", null);
        algebra = courseService.addOwnLesson(tutorId, algebra.id(), "А3", null);

        var geometry = courseService.createCourse(tutorId, student.id(), null, "Геометрия");
        geometry = courseService.addOwnLesson(tutorId, geometry.id(), "Г1", null);
        geometry = courseService.addOwnLesson(tutorId, geometry.id(), "Г2", null);

        var baseMonday = LocalDate.now(ZONE).plusWeeks(1).with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY));
        var endDate = baseMonday.plusDays(13);

        var batch = recurringService.createRulesBatch(tutorId, List.of(
                new RecurringRuleService.RuleSpec(
                        student.id(), RecurrenceType.WEEKLY, 1, List.of((short) 2),
                        LocalTime.of(17, 0), "Europe/Moscow", 60, baseMonday, endDate, algebra.id()),
                new RecurringRuleService.RuleSpec(
                        student.id(), RecurrenceType.WEEKLY, 1, List.of((short) 3),
                        LocalTime.of(15, 0), "Europe/Moscow", 60, baseMonday, endDate, algebra.id()),
                new RecurringRuleService.RuleSpec(
                        student.id(), RecurrenceType.WEEKLY, 1, List.of((short) 5),
                        LocalTime.of(18, 0), "Europe/Moscow", 60, baseMonday, endDate, geometry.id())
        ));
        assertThat(batch.generatedCount()).isEqualTo(6);
        assertThat(batch.rules()).extracting(com.infsys.schedule.application.RecurringRuleView::courseTitle)
                .containsExactly("Алгебра", "Алгебра", "Геометрия");

        entityManager.flush();
        entityManager.clear();

        var calendar = lessonService.getCalendar(
                tutorId,
                baseMonday.atStartOfDay(ZONE).toInstant(),
                endDate.plusDays(1).atStartOfDay(ZONE).toInstant(),
                false);
        assertThat(calendar.lessons()).hasSize(6);
        // Вт нед 1 -> А1, Ср нед 1 -> А2, Пт нед 1 -> Г1, Вт нед 2 -> А3, Ср нед 2 -> пусто, Пт нед 2 -> Г2
        assertThat(calendar.lessons().get(0).topics()).extracting(LessonTopicSummary::title).containsExactly("А1");
        assertThat(calendar.lessons().get(1).topics()).extracting(LessonTopicSummary::title).containsExactly("А2");
        assertThat(calendar.lessons().get(2).topics()).extracting(LessonTopicSummary::title).containsExactly("Г1");
        assertThat(calendar.lessons().get(3).topics()).extracting(LessonTopicSummary::title).containsExactly("А3");
        assertThat(calendar.lessons().get(4).topics()).isEmpty();
        assertThat(calendar.lessons().get(5).topics()).extracting(LessonTopicSummary::title).containsExactly("Г2");
    }
}
