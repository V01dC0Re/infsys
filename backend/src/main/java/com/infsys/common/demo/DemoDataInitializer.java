package com.infsys.common.demo;

import com.infsys.curriculum.persistence.CourseTemplate;
import com.infsys.curriculum.persistence.CourseTemplateRepository;
import com.infsys.curriculum.persistence.StudentCourse;
import com.infsys.curriculum.persistence.StudentCourseRepository;
import com.infsys.curriculum.persistence.StudentLesson;
import com.infsys.curriculum.persistence.StudentLessonRepository;
import com.infsys.curriculum.persistence.TemplateLesson;
import com.infsys.curriculum.persistence.TemplateLessonRepository;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.schedule.persistence.LessonRepository;
import com.infsys.students.persistence.StudentProfile;
import com.infsys.students.persistence.StudentProfileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Наполняет пустую базу данными для демонстрации.
 * На базе с существующими учётными записями ничего не делает.
 *
 * <p>Курс Анны назначается из шаблона: структура — копия ссылок, контент
 * наследуется. Марк показывается без курса, чтобы демонстрировать пустое
 * состояние.
 */
@Component
public class DemoDataInitializer implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DemoDataInitializer.class);

    private final UserAccountRepository accounts;
    private final StudentProfileRepository students;
    private final CourseTemplateRepository templates;
    private final TemplateLessonRepository templateLessons;
    private final StudentCourseRepository courses;
    private final StudentLessonRepository courseLessons;
    private final LessonRepository lessons;
    private final ZoneId zone;
    private final String demoEmail;

    public DemoDataInitializer(UserAccountRepository accounts,
                               StudentProfileRepository students,
                               CourseTemplateRepository templates,
                               TemplateLessonRepository templateLessons,
                               StudentCourseRepository courses,
                               StudentLessonRepository courseLessons,
                               LessonRepository lessons,
                               @Value("${app.time-zone:Europe/Moscow}") String zone,
                               @Value("${app.demo-tutor-email:demo@example.test}") String demoEmail) {
        this.accounts = accounts;
        this.students = students;
        this.templates = templates;
        this.templateLessons = templateLessons;
        this.courses = courses;
        this.courseLessons = courseLessons;
        this.lessons = lessons;
        this.zone = ZoneId.of(zone);
        this.demoEmail = demoEmail;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (accounts.count() > 0) {
            return;
        }
        var tutorId = accounts.save(new UserAccount(demoEmail, "{noop}demo")).getId();
        var annaId = students.save(new StudentProfile(tutorId, "Анна")).getId();
        students.save(new StudentProfile(tutorId, "Марк"));

        var templateId = templates.save(new CourseTemplate(tutorId, "Алгебра: базовый курс",
                "Базовая программа по уравнениям и неравенствам")).getId();
        var titles = List.of("Линейные уравнения", "Квадратные уравнения", "Неравенства");
        var templateLessons = new ArrayList<TemplateLesson>();
        for (int i = 0; i < titles.size(); i++) {
            var templateLesson = new TemplateLesson(templateId, i, titles.get(i));
            templateLesson.updateContent(titles.get(i), "Тема " + (i + 1) + " базового курса", 60, java.time.Instant.now());
            templateLessons.add(templateLessonsSave(templateLesson));
        }

        // Назначение шаблона: копируются ссылки и порядок, контент не копируется.
        var course = courses.saveAndFlush(new StudentCourse(annaId, templateId));
        var courseLessonsCreated = new ArrayList<StudentLesson>();
        for (int i = 0; i < templateLessons.size(); i++) {
            courseLessonsCreated.add(new StudentLesson(course.getId(), templateLessons.get(i).getId(), i, null));
        }
        courseLessons.saveAllAndFlush(courseLessonsCreated);

        var tomorrow = ZonedDateTime.now(zone).plusDays(1)
                .withHour(10).withMinute(0).withSecond(0).withNano(0).toInstant();
        var first = lessons.save(new Lesson(tutorId, annaId, tomorrow, tomorrow.plus(Duration.ofHours(1))));
        var secondStart = tomorrow.plus(Duration.ofDays(2)).plus(Duration.ofHours(5));
        var second = lessons.save(new Lesson(tutorId, annaId, secondStart, secondStart.plus(Duration.ofHours(1))));
        courseLessonsCreated.get(0).assignToLesson(first.getId(), (short) 0);
        courseLessonsCreated.get(1).assignToLesson(second.getId(), (short) 0);
        courseLessons.saveAllAndFlush(courseLessonsCreated);

        log.info("Демо-данные созданы: преподаватель {}, учеников 2, уроков 3", demoEmail);
    }

    private TemplateLesson templateLessonsSave(TemplateLesson lesson) {
        return templateLessons.save(lesson);
    }
}
