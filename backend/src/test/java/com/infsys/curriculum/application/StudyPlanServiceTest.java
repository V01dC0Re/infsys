package com.infsys.curriculum.application;

import com.infsys.common.application.ConflictException;
import com.infsys.curriculum.domain.TopicPriority;
import com.infsys.curriculum.persistence.CourseTemplate;
import com.infsys.curriculum.persistence.CourseTemplateRepository;
import com.infsys.curriculum.persistence.PlanItem;
import com.infsys.curriculum.persistence.PlanItemRepository;
import com.infsys.curriculum.persistence.StudyPlan;
import com.infsys.curriculum.persistence.StudyPlanRepository;
import com.infsys.curriculum.persistence.TemplateTopic;
import com.infsys.curriculum.persistence.TemplateTopicRepository;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.schedule.application.LessonSummaryQueryService;
import com.infsys.schedule.application.LessonSummaryQueryService.LessonBrief;
import com.infsys.schedule.application.ScheduleService;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.students.application.StudentService;
import com.infsys.students.application.StudentSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StudyPlanServiceTest {
    private static final long TUTOR_ID = 1L;
    private static final long STUDENT_ID = 10L;
    private static final long TEMPLATE_ID = 20L;
    private static final long PLAN_ID = 30L;
    private static final long LESSON_ID = 40L;

    @Mock private StudyPlanRepository studyPlans;
    @Mock private PlanItemRepository planItems;
    @Mock private CourseTemplateRepository templates;
    @Mock private TemplateTopicRepository templateTopics;
    @Mock private StudentService studentService;
    @Mock private ScheduleService scheduleService;
    @Mock private LessonSummaryQueryService lessonQueryService;

    private StudyPlanService service;

    @BeforeEach
    void setUp() {
        service = new StudyPlanService(studyPlans, planItems, templates, templateTopics,
                studentService, scheduleService, lessonQueryService);
    }

    @Test
    void clonesTemplateIntoIndependentStudyPlan() {
        var student = new StudentSummary(STUDENT_ID, "Анна", null, null);
        when(studentService.requireOwned(TUTOR_ID, STUDENT_ID)).thenReturn(student);

        var template = new CourseTemplate(TUTOR_ID, "Алгебра");
        ReflectionTestUtils.setField(template, "id", TEMPLATE_ID);
        when(templates.findByIdAndTutorId(TEMPLATE_ID, TUTOR_ID)).thenReturn(Optional.of(template));

        var topic1 = new TemplateTopic(TEMPLATE_ID, 0, "Линейные уравнения");
        topic1.setDescription("Базовые задачи");
        ReflectionTestUtils.setField(topic1, "id", 101L);
        var topic2 = new TemplateTopic(TEMPLATE_ID, 1, "Квадратные уравнения");
        ReflectionTestUtils.setField(topic2, "id", 102L);
        when(templateTopics.findByTemplateIdOrderByPosition(TEMPLATE_ID)).thenReturn(List.of(topic1, topic2));

        when(studyPlans.saveAndFlush(any(StudyPlan.class))).thenAnswer(inv -> {
            StudyPlan plan = inv.getArgument(0);
            ReflectionTestUtils.setField(plan, "id", PLAN_ID);
            return plan;
        });
        when(planItems.saveAllAndFlush(anyList())).thenAnswer(inv -> {
            List<PlanItem> saved = inv.getArgument(0);
            for (int i = 0; i < saved.size(); i++) {
                ReflectionTestUtils.setField(saved.get(i), "id", 200L + i);
            }
            return saved;
        });

        var created = service.createPlan(TUTOR_ID, STUDENT_ID, TEMPLATE_ID, null);

        assertThat(created.title()).isEqualTo("Алгебра");
        assertThat(created.items()).hasSize(2);
        assertThat(created.items().get(0).sourceTopicId()).isEqualTo(101L);
        assertThat(created.items().get(0).priority()).isEqualTo(TopicPriority.STANDARD);
        assertThat(created.items().get(1).title()).isEqualTo("Квадратные уравнения");
    }

    @Test
    void assignsAndPairsTopicsAndEnforcesPlanAndLessonConstraints() {
        when(scheduleService.lockTutor(TUTOR_ID)).thenReturn(new UserAccount("t@e.t", "h"));
        var lesson = new LessonBrief(LESSON_ID, STUDENT_ID,
                Instant.parse("2035-03-05T07:00:00Z"),
                Instant.parse("2035-03-05T08:00:00Z"),
                LessonStatus.SCHEDULED);
        when(lessonQueryService.requireOwned(TUTOR_ID, LESSON_ID)).thenReturn(lesson);

        var plan = new StudyPlan(STUDENT_ID, null, "Алгебра");
        ReflectionTestUtils.setField(plan, "id", PLAN_ID);
        when(studyPlans.findById(PLAN_ID)).thenReturn(Optional.of(plan));
        when(studentService.requireOwned(TUTOR_ID, STUDENT_ID))
                .thenReturn(new StudentSummary(STUDENT_ID, "Анна", null, null));

        var item1 = item(201L, PLAN_ID, 0, "Тема 1");
        var item2 = item(202L, PLAN_ID, 1, "Тема 2");
        when(planItems.findAllById(List.of(201L, 202L))).thenReturn(List.of(item1, item2));
        when(planItems.findByLessonIdOrderByLessonPosition(LESSON_ID)).thenReturn(List.of());
        when(planItems.findByStudyPlanIdOrderByPosition(PLAN_ID)).thenReturn(List.of(item1, item2));

        var result = service.pairAdjacentTopicsOnLesson(TUTOR_ID, PLAN_ID, 201L, LESSON_ID);

        assertThat(result.items().get(0).lessonId()).isEqualTo(LESSON_ID);
        assertThat(result.items().get(0).lessonPosition()).isEqualTo((short) 0);
        assertThat(result.items().get(1).lessonId()).isEqualTo(LESSON_ID);
        assertThat(result.items().get(1).lessonPosition()).isEqualTo((short) 1);

        // Запрет более 2 тем
        assertThatThrownBy(() -> service.assignLessonTopics(TUTOR_ID, LESSON_ID, List.of(1L, 2L, 3L)))
                .isInstanceOf(IllegalArgumentException.class);

        // Запрет тем из разных планов на одном уроке
        var otherPlanItem = item(301L, 999L, 0, "Чужая тема");
        when(planItems.findAllById(List.of(201L, 301L))).thenReturn(List.of(item1, otherPlanItem));
        assertThatThrownBy(() -> service.assignLessonTopics(TUTOR_ID, LESSON_ID, List.of(201L, 301L)))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("PLAN_MISMATCH");
    }

    @Test
    void rejectsAssigningTopicsToCompletedLesson() {
        when(scheduleService.lockTutor(TUTOR_ID)).thenReturn(new UserAccount("t@e.t", "h"));
        when(lessonQueryService.requireOwned(TUTOR_ID, LESSON_ID))
                .thenReturn(new LessonBrief(LESSON_ID, STUDENT_ID,
                        Instant.parse("2035-03-05T07:00:00Z"),
                        Instant.parse("2035-03-05T08:00:00Z"),
                        LessonStatus.COMPLETED));

        assertThatThrownBy(() -> service.assignLessonTopics(TUTOR_ID, LESSON_ID, List.of(201L)))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("INVALID_STATUS_TRANSITION");
    }

    private static PlanItem item(long id, long planId, int pos, String title) {
        var item = new PlanItem(planId, null, pos, title);
        ReflectionTestUtils.setField(item, "id", id);
        return item;
    }
}
