package com.infsys.common.demo;

import com.infsys.curriculum.persistence.CourseTemplate;
import com.infsys.curriculum.persistence.CourseTemplateRepository;
import com.infsys.curriculum.persistence.PlanItem;
import com.infsys.curriculum.persistence.PlanItemRepository;
import com.infsys.curriculum.persistence.StudyPlan;
import com.infsys.curriculum.persistence.StudyPlanRepository;
import com.infsys.curriculum.persistence.TemplateTopic;
import com.infsys.curriculum.persistence.TemplateTopicRepository;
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
import java.util.List;

/**
 * Наполняет пустую базу данными для демонстрации подбора окон.
 * На базе с существующими учётными записями ничего не делает.
 */
@Component
public class DemoDataInitializer implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(DemoDataInitializer.class);

    private final UserAccountRepository accounts;
    private final StudentProfileRepository students;
    private final CourseTemplateRepository templates;
    private final TemplateTopicRepository topics;
    private final StudyPlanRepository plans;
    private final PlanItemRepository items;
    private final LessonRepository lessons;
    private final ZoneId zone;
    private final String demoEmail;

    public DemoDataInitializer(UserAccountRepository accounts,
                               StudentProfileRepository students,
                               CourseTemplateRepository templates,
                               TemplateTopicRepository topics,
                               StudyPlanRepository plans,
                               PlanItemRepository items,
                               LessonRepository lessons,
                               @Value("${app.time-zone:Europe/Moscow}") String zone,
                               @Value("${app.demo-tutor-email:demo@example.test}") String demoEmail) {
        this.accounts = accounts;
        this.students = students;
        this.templates = templates;
        this.topics = topics;
        this.plans = plans;
        this.items = items;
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
        var markId = students.save(new StudentProfile(tutorId, "Марк")).getId();

        var templateId = templates.save(new CourseTemplate(tutorId, "Алгебра: базовый курс",
                "Базовая программа по уравнениям и неравенствам")).getId();
        var templateTopics = List.of(
                topics.save(new TemplateTopic(templateId, 0, "Линейные уравнения")),
                topics.save(new TemplateTopic(templateId, 1, "Квадратные уравнения")),
                topics.save(new TemplateTopic(templateId, 2, "Неравенства")));

        var planId = plans.save(new StudyPlan(annaId, templateId, "Алгебра: базовый курс")).getId();
        var planItems = templateTopics.stream()
                .map(topic -> items.save(new PlanItem(planId, topic.getId(), topic.getPosition(), topic.getTitle())))
                .toList();

        var tomorrow = ZonedDateTime.now(zone).plusDays(1)
                .withHour(10).withMinute(0).withSecond(0).withNano(0).toInstant();
        var first = lessons.save(new Lesson(tutorId, annaId, tomorrow, tomorrow.plus(Duration.ofHours(1))));
        // Второй урок Анны — через день в 15:00, чтобы неделя выглядела разнообразнее.
        var secondStart = tomorrow.plus(Duration.ofDays(2)).plus(Duration.ofHours(5));
        var second = lessons.save(new Lesson(tutorId, annaId, secondStart, secondStart.plus(Duration.ofHours(1))));
        planItems.get(0).assignToLesson(first.getId(), (short) 0);
        planItems.get(1).assignToLesson(second.getId(), (short) 0);

        var markStart = tomorrow.plus(Duration.ofHours(2));
        lessons.save(new Lesson(tutorId, markId, markStart, markStart.plus(Duration.ofHours(1))));

        log.info("Демо-данные созданы: преподаватель {}, учеников 2, уроков 3", demoEmail);
    }
}