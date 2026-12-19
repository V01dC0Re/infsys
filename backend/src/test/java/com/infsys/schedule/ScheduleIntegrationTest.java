package com.infsys.schedule;

import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.CourseMaterialService;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.curriculum.persistence.StudentCourse;
import com.infsys.curriculum.persistence.StudentCourseRepository;
import com.infsys.curriculum.persistence.StudentLesson;
import com.infsys.curriculum.persistence.StudentLessonRepository;
import com.infsys.identity.application.TutorLock;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.schedule.application.LessonApplicationService;
import com.infsys.schedule.application.LessonSummaryQueryService;
import com.infsys.schedule.application.ScheduleService;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.schedule.persistence.LessonCancellation;
import com.infsys.schedule.persistence.LessonRepository;
import com.infsys.students.application.StudentService;
import com.infsys.students.persistence.StudentProfile;
import com.infsys.students.persistence.StudentProfileRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.orm.jpa.JpaSystemException;

import java.sql.SQLException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = {
        "spring.datasource.url=${PERSISTENCE_TEST_DB_URL}",
        "spring.datasource.username=${PERSISTENCE_TEST_DB_USERNAME:infsys}",
        "spring.datasource.password=${PERSISTENCE_TEST_DB_PASSWORD:infsys}"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "PERSISTENCE_TEST_DB_URL", matches = "jdbc:postgresql:.+")
@Import({
        ScheduleService.class,
        TutorLock.class,
        LessonApplicationService.class,
        LessonCancellation.class,
        StudentService.class,
        StudentCourseService.class,
        CourseMaterialService.class,
        LessonSummaryQueryService.class
})
class ScheduleIntegrationTest {

    @Autowired private EntityManager entityManager;
    @Autowired private UserAccountRepository accounts;
    @Autowired private StudentProfileRepository students;
    @Autowired private StudentCourseRepository courses;
    @Autowired private StudentLessonRepository courseLessons;
    @Autowired private LessonRepository lessonRepository;
    @Autowired private LessonApplicationService lessonService;

    @Test
    void executesFullLessonLifecycleAndCascadesTopicsAgainstPostgres() {
        var tutorId = accounts.save(new UserAccount(UUID.randomUUID() + "@example.test", "hash")).getId();
        var studentId = students.save(new StudentProfile(tutorId, "Анна")).getId();
        var ownCourse = new StudentCourse(studentId, null);
        ownCourse.overrideTitle("Свой курс");
        var courseId = courses.save(ownCourse).getId();

        var day1 = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.DAYS);
        var day2 = day1.plus(1, ChronoUnit.DAYS);

        var first = lessonService.createLesson(tutorId, studentId, day1, day1.plus(1, ChronoUnit.HOURS));
        var second = lessonService.createLesson(tutorId, studentId, day2, day2.plus(1, ChronoUnit.HOURS));

        // Свой урок курса: без ссылки на шаблон, контент в оверлее.
        var item1 = new StudentLesson(courseId, null, 0, "Тема 1");
        item1.assignToLesson(first.id(), (short) 0);
        courseLessons.save(item1);
        entityManager.flush();
        entityManager.clear();

        // Перенос первого урока на +30 минут: тема остаётся привязанной
        var rescheduled = lessonService.rescheduleLesson(
                tutorId, first.id(), first.version(),
                day1.plus(30, ChronoUnit.MINUTES), day1.plus(90, ChronoUnit.MINUTES));
        assertThat(rescheduled.status()).isEqualTo(LessonStatus.RESCHEDULED);
        assertThat(rescheduled.version()).isEqualTo(1);
        assertThat(rescheduled.topics()).extracting(LessonTopicSummary::title).containsExactly("Тема 1");

        // Отмена первого урока: тема каскадно сдвигается на второй урок
        var cancelled = lessonService.cancelLesson(tutorId, first.id(), rescheduled.version());
        assertThat(cancelled.status()).isEqualTo(LessonStatus.CANCELLED);
        assertThat(cancelled.topics()).isEmpty();

        var calendar = lessonService.getCalendar(
                tutorId, day1.minus(1, ChronoUnit.HOURS), day2.plus(2, ChronoUnit.HOURS), false);
        assertThat(calendar.lessons()).hasSize(1);
        assertThat(calendar.lessons().get(0).id()).isEqualTo(second.id());
        assertThat(calendar.lessons().get(0).topics()).extracting(LessonTopicSummary::title).containsExactly("Тема 1");

        // Завершение второго урока
        var completed = lessonService.completeLesson(tutorId, second.id(), second.version());
        assertThat(completed.status()).isEqualTo(LessonStatus.COMPLETED);
    }

    @Test
    void rejectsBufferOverlapOnCreateLessonViaTrigger() {
        var tutorId = accounts.save(new UserAccount(UUID.randomUUID() + "@example.test", "hash")).getId();
        var studentId = students.save(new StudentProfile(tutorId, "Анна")).getId();
        var day1 = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.DAYS);

        lessonService.createLesson(tutorId, studentId, day1, day1.plus(1, ChronoUnit.HOURS));

        // Дубля проверки в Java нет: конфликт отсекает триггер и приходит как PZ001.
        assertThatThrownBy(() -> lessonService.createLesson(
                tutorId, studentId, day1.plus(62, ChronoUnit.MINUTES), day1.plus(122, ChronoUnit.MINUTES)))
                .isInstanceOf(JpaSystemException.class)
                .satisfies(exception -> assertThat(sqlStateOf(exception)).isEqualTo("PZ001"));
    }

    @Test
    void rejectsBufferOverlapInDatabaseTrigger() {
        var tutorId = accounts.save(new UserAccount(UUID.randomUUID() + "@example.test", "hash")).getId();
        var studentId = students.save(new StudentProfile(tutorId, "Анна")).getId();
        var day1 = Instant.now().truncatedTo(ChronoUnit.MINUTES).plus(1, ChronoUnit.DAYS);

        lessonService.createLesson(tutorId, studentId, day1, day1.plus(1, ChronoUnit.HOURS));

        // Конфликт должен опознаваться по SQLSTATE из V4, а не по тексту сообщения.
        assertThatThrownBy(() -> lessonRepository.saveAndFlush(
                new Lesson(tutorId, studentId, day1.plus(62, ChronoUnit.MINUTES), day1.plus(122, ChronoUnit.MINUTES))))
                .isInstanceOf(JpaSystemException.class)
                .satisfies(exception -> assertThat(sqlStateOf(exception)).isEqualTo("PZ001"));
    }

    private static String sqlStateOf(Throwable throwable) {
        for (var current = throwable; current != null; current = current.getCause()) {
            if (current instanceof SQLException sqlException) {
                for (var nested = sqlException; nested != null; nested = nested.getNextException()) {
                    if (nested.getSQLState() != null) {
                        return nested.getSQLState();
                    }
                }
            }
        }
        return null;
    }
}
