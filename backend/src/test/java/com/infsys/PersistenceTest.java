package com.infsys;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.infsys.curriculum.persistence.*;
import com.infsys.identity.persistence.*;
import com.infsys.materials.persistence.*;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.*;
import com.infsys.students.persistence.*;
import com.infsys.workspace.persistence.*;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest(properties = {
        "spring.datasource.url=${PERSISTENCE_TEST_DB_URL}",
        "spring.datasource.username=${PERSISTENCE_TEST_DB_USERNAME:infsys}",
        "spring.datasource.password=${PERSISTENCE_TEST_DB_PASSWORD:infsys}"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@EnabledIfEnvironmentVariable(named = "PERSISTENCE_TEST_DB_URL", matches = "jdbc:postgresql:.+")
@Import(LessonCancellation.class)
class PersistenceTest {
    @Autowired private EntityManager entityManager;
    @Autowired private UserAccountRepository accounts;
    @Autowired private StudentProfileRepository students;
    @Autowired private RecurringRuleRepository rules;
    @Autowired private LessonRepository lessons;
    @Autowired private CourseTemplateRepository templates;
    @Autowired private TemplateLessonRepository templateLessons;
    @Autowired private StudentCourseRepository courses;
    @Autowired private StudentLessonRepository courseLessons;
    @Autowired private MaterialRepository materials;
    @Autowired private LessonMaterialRepository lessonMaterials;
    @Autowired private StudentLessonMaterialRepository lessonTopicMaterials;
    @Autowired private BoardSceneRepository scenes;
    @Autowired private RefreshSessionRepository sessions;
    @Autowired private LessonCancellation cancellation;

    @Test
    void savesAndReloadsMvpDataAndCancelsLesson() {
        String email = UUID.randomUUID() + "@example.test";
        long tutorId = accounts.save(new UserAccount(email, "fixture")).getId();
        assertThat(accounts.findByIdForUpdate(tutorId)).isPresent();
        long studentId = students.save(new StudentProfile(tutorId, "Student")).getId();
        Instant start = Instant.now().truncatedTo(ChronoUnit.SECONDS).plus(1, ChronoUnit.DAYS);
        LocalDate instanceDate = LocalDate.now().plusDays(1);
        long ruleId = rules.save(new RecurringRule(studentId, (short) instanceDate.getDayOfWeek().getValue(),
                LocalTime.of(9, 0), 60, instanceDate)).getId();

        Lesson startingLesson = new Lesson(tutorId, studentId, start, start.plus(1, ChronoUnit.HOURS));
        startingLesson.setRecurringSource(ruleId, instanceDate);
        startingLesson.updatePreparation(true, false, false, false, start);
        long firstLessonId = lessons.save(startingLesson).getId();
        long nextLessonId = lessons.save(new Lesson(tutorId, studentId, start.plus(1, ChronoUnit.DAYS),
                start.plus(25, ChronoUnit.HOURS))).getId();

        long templateId = templates.save(new CourseTemplate(tutorId, "Course")).getId();
        long templateLessonId = templateLessons.save(new TemplateLesson(templateId, 0, "Topic")).getId();
        long courseId = courses.save(new StudentCourse(studentId, templateId)).getId();
        StudentLesson courseLesson = new StudentLesson(courseId, templateLessonId, 0, null);
        courseLesson.assignToLesson(firstLessonId, (short) 0);
        long courseLessonId = courseLessons.save(courseLesson).getId();

        long materialId = materials.save(new Material(tutorId, "doc.txt", UUID.randomUUID().toString(),
                "text/plain", 12)).getId();
        lessonMaterials.save(new LessonMaterial(firstLessonId, materialId));
        lessonTopicMaterials.save(new StudentLessonMaterial(courseLessonId, materialId));
        var sceneData = JsonNodeFactory.instance.objectNode().put("title", "Board");
        scenes.save(new BoardScene(firstLessonId, sceneData));
        UUID family = UUID.randomUUID();
        String tokenHash = UUID.randomUUID().toString();
        sessions.save(new RefreshSession(tutorId, tokenHash, family, start));
        entityManager.flush();
        entityManager.clear();

        assertThat(accounts.findByEmail(email).orElseThrow().getBufferMinutes()).isEqualTo(5);
        assertThat(lessons.existsByRecurringRuleIdAndSourceInstanceDate(ruleId, instanceDate)).isTrue();
        assertThat(lessons.findCalendarLessons(tutorId, start.minusSeconds(1), start.plusSeconds(1)))
                .extracting(Lesson::getId).containsExactly(firstLessonId);
        assertThat(lessons.findById(firstLessonId).orElseThrow().isHomeworkChecked()).isTrue();
        assertThat(materials.sumSizeBytesByOwnerId(tutorId)).isEqualTo(12);
        assertThat(lessonMaterials.findByIdLessonId(firstLessonId)).extracting(LessonMaterial::getId)
                .containsExactly(new LessonMaterial.Key(firstLessonId, materialId));
        assertThat(lessonTopicMaterials.findByIdStudentLessonId(courseLessonId))
                .extracting(StudentLessonMaterial::getId)
                .containsExactly(new StudentLessonMaterial.Key(courseLessonId, materialId));
        assertThat(scenes.findById(firstLessonId).orElseThrow().getSceneData()).isEqualTo(sceneData);
        assertThat(sessions.findByTokenHash(tokenHash).orElseThrow().getFamily()).isEqualTo(family);

        cancellation.cancelAndReassign(tutorId, firstLessonId);

        Lesson cancelled = lessons.findById(firstLessonId).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(LessonStatus.CANCELLED);
        assertThat(cancelled.getVersion()).isEqualTo(1);
        assertThat(courseLessons.findByLessonIdOrderByLessonPosition(nextLessonId))
                .extracting(StudentLesson::getId)
                .containsExactly(courseLessonId);
    }
}