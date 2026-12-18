package com.infsys.schedule.application;

import com.infsys.common.application.ConflictException;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.identity.application.TutorLock;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.schedule.domain.RecurrenceType;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.schedule.persistence.LessonCancellation;
import com.infsys.schedule.persistence.LessonRepository;
import com.infsys.schedule.persistence.RecurringRule;
import com.infsys.schedule.persistence.RecurringRuleRepository;
import com.infsys.students.application.StudentService;
import com.infsys.students.application.StudentSummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RecurringRuleServiceTest {
    private static final long TUTOR_ID = 1L;
    private static final long STUDENT_ID = 10L;
    private static final ZoneId ZONE = ZoneId.of("Europe/Moscow");

    @Mock private RecurringRuleRepository rules;
    @Mock private LessonRepository lessons;
    @Mock private LessonCancellation lessonCancellation;
    @Mock private ScheduleService scheduleService;
    @Mock private StudentService studentService;
    @Mock private StudentCourseService courseService;
    @Mock private TutorLock tutorLock;

    private RecurringRuleService service;
    private UserAccount tutor;

    @BeforeEach
    void setUp() {
        service = new RecurringRuleService(
                rules, lessons, lessonCancellation, scheduleService, studentService, courseService, tutorLock,
                "Europe/Moscow", 90);
        tutor = new UserAccount("tutor@example.test", "hash");
        ReflectionTestUtils.setField(tutor, "id", TUTOR_ID);
        tutor.setBufferMinutes(5);
        lenient().when(lessons.saveAndFlush(any(Lesson.class))).thenAnswer(inv -> {
            Lesson l = inv.getArgument(0);
            if (l.getId() == null) {
                ReflectionTestUtils.setField(l, "id", 500L);
            }
            return l;
        });
    }

    @Test
    void createsRuleAndGeneratesWeeklyLessonsWithinPeriod() {
        var tomorrow = LocalDate.now(ZONE).plusDays(1);
        var endsOn = tomorrow.plusDays(14);
        var dayOfWeek = (short) tomorrow.getDayOfWeek().getValue();

        when(tutorLock.lock(TUTOR_ID)).thenReturn(tutor);
        when(studentService.requireOwned(TUTOR_ID, STUDENT_ID))
                .thenReturn(new StudentSummary(STUDENT_ID, "Анна", null, null));
        when(rules.saveAndFlush(any(RecurringRule.class))).thenAnswer(inv -> {
            RecurringRule rule = inv.getArgument(0);
            ReflectionTestUtils.setField(rule, "id", 50L);
            return rule;
        });

        var result = service.createRule(
                TUTOR_ID, STUDENT_ID, dayOfWeek, LocalTime.of(10, 0), "Europe/Moscow", 60, tomorrow, endsOn);

        assertThat(result.generatedCount()).isEqualTo(3);
        assertThat(result.rule().id()).isEqualTo(50L);
        verify(lessons, times(3)).saveAndFlush(any(Lesson.class));
    }

    @Test
    void createRuleThrowsSlotConflictWhenGeneratedSlotOverlaps() {
        var tomorrow = LocalDate.now(ZONE).plusDays(1);
        var dayOfWeek = (short) tomorrow.getDayOfWeek().getValue();

        when(tutorLock.lock(TUTOR_ID)).thenReturn(tutor);
        when(studentService.requireOwned(TUTOR_ID, STUDENT_ID))
                .thenReturn(new StudentSummary(STUDENT_ID, "Анна", null, null));
        when(rules.saveAndFlush(any(RecurringRule.class))).thenAnswer(inv -> {
            RecurringRule rule = inv.getArgument(0);
            ReflectionTestUtils.setField(rule, "id", 51L);
            return rule;
        });
        doThrow(new ConflictException("SLOT_CONFLICT", "Пересечение"))
                .when(scheduleService)
                .ensureSlotAvailable(eq(TUTOR_ID), eq(5), any(Instant.class), any(Instant.class), isNull());

        assertThatThrownBy(() -> service.createRule(
                TUTOR_ID, STUDENT_ID, dayOfWeek, LocalTime.of(10, 0), null, 60, tomorrow, tomorrow.plusDays(7)))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("SLOT_CONFLICT");
    }

    @Test
    void deleteRuleCancelsFutureLessonsWhenRequested() {
        var tomorrow = LocalDate.now(ZONE).plusDays(1);
        var rule = new RecurringRule(STUDENT_ID, (short) 1, LocalTime.of(10, 0), 60, tomorrow);
        ReflectionTestUtils.setField(rule, "id", 77L);

        var futureLesson = new Lesson(TUTOR_ID, STUDENT_ID,
                Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));
        ReflectionTestUtils.setField(futureLesson, "id", 900L);

        when(tutorLock.lock(TUTOR_ID)).thenReturn(tutor);
        when(rules.findById(77L)).thenReturn(Optional.of(rule));
        when(studentService.requireOwned(TUTOR_ID, STUDENT_ID))
                .thenReturn(new StudentSummary(STUDENT_ID, "Анна", null, null));
        when(lessons.findByTutorIdAndRecurringRuleIdAndStatusInAndStartAtAfterOrderByStartAtAsc(
                eq(TUTOR_ID), eq(77L), any(), any(Instant.class)))
                .thenReturn(List.of(futureLesson));

        service.deleteRule(TUTOR_ID, 77L, true);

        verify(lessonCancellation).cancelAndReassign(TUTOR_ID, 900L);
        verify(rules).delete(rule);
    }

    @Test
    void extendRuleSkipsExistingAndConflictingInstances() {
        var tomorrow = LocalDate.now(ZONE).plusDays(1);
        var second = tomorrow.plusWeeks(1);
        var third = tomorrow.plusWeeks(2);
        var rule = new RecurringRule(STUDENT_ID, (short) tomorrow.getDayOfWeek().getValue(),
                LocalTime.of(10, 0), 60, tomorrow);
        rule.setEndsOn(third);
        ReflectionTestUtils.setField(rule, "id", 88L);

        when(tutorLock.lock(TUTOR_ID)).thenReturn(tutor);
        when(rules.findById(88L)).thenReturn(Optional.of(rule));
        when(studentService.requireOwned(TUTOR_ID, STUDENT_ID))
                .thenReturn(new StudentSummary(STUDENT_ID, "Анна", null, null));
        when(lessons.existsByRecurringRuleIdAndSourceInstanceDate(88L, tomorrow)).thenReturn(true);
        when(lessons.existsByRecurringRuleIdAndSourceInstanceDate(88L, second)).thenReturn(false);
        when(lessons.existsByRecurringRuleIdAndSourceInstanceDate(88L, third)).thenReturn(false);

        doThrow(new ConflictException("SLOT_CONFLICT", "Занято"))
                .doNothing()
                .when(scheduleService)
                .ensureSlotAvailable(eq(TUTOR_ID), anyInt(), any(), any(), isNull());

        int created = service.extendRule(TUTOR_ID, 88L);
        assertThat(created).isEqualTo(1);
        verify(lessons, times(1)).saveAndFlush(any(Lesson.class));
    }

    @Test
    void createsFlexibleMultiDayAndIntervalRules() {
        var today = LocalDate.now(ZONE);
        var monday = today.plusWeeks(1).with(java.time.DayOfWeek.MONDAY);
        var twoWeeksLater = monday.plusDays(18);

        when(tutorLock.lock(TUTOR_ID)).thenReturn(tutor);
        when(studentService.requireOwned(TUTOR_ID, STUDENT_ID))
                .thenReturn(new StudentSummary(STUDENT_ID, "Анна", null, null));
        when(rules.saveAndFlush(any(RecurringRule.class))).thenAnswer(inv -> {
            RecurringRule r = inv.getArgument(0);
            ReflectionTestUtils.setField(r, "id", 91L);
            return r;
        });

        // Вт (2) и Чт (4), раз в 2 недели: неделя 0 (Вт, Чт) + неделя 2 (Вт, Чт) = 4 занятия
        var multi = service.createRule(
                TUTOR_ID,
                STUDENT_ID,
                RecurrenceType.WEEKLY,
                2,
                List.of((short) 4, (short) 2),
                LocalTime.of(17, 0),
                "Europe/Moscow",
                60,
                monday,
                twoWeeksLater);

        assertThat(multi.rule().daysOfWeek()).containsExactly((short) 2, (short) 4);
        assertThat(multi.rule().intervalValue()).isEqualTo(2);
        assertThat(multi.generatedCount()).isEqualTo(4);

        // Каждые 3 дня на горизонте 7 дней: день 0, +3, +6 = 3 занятия
        var intervalRes = service.createRule(
                TUTOR_ID,
                STUDENT_ID,
                RecurrenceType.INTERVAL_DAYS,
                3,
                null,
                LocalTime.of(18, 0),
                "Europe/Moscow",
                60,
                monday,
                monday.plusDays(7));
        assertThat(intervalRes.rule().recurrenceType()).isEqualTo(RecurrenceType.INTERVAL_DAYS);
        assertThat(intervalRes.generatedCount()).isEqualTo(3);

        var batchRes = service.createRulesBatch(TUTOR_ID, List.of(
                new RecurringRuleService.RuleSpec(
                        STUDENT_ID, RecurrenceType.WEEKLY, 1, List.of((short) 1),
                        LocalTime.of(16, 0), "Europe/Moscow", 60, monday, twoWeeksLater),
                new RecurringRuleService.RuleSpec(
                        STUDENT_ID, RecurrenceType.WEEKLY, 1, List.of((short) 3),
                        LocalTime.of(18, 30), "Europe/Moscow", 90, monday, twoWeeksLater)));
        assertThat(batchRes.rules()).hasSize(2);
        assertThat(batchRes.generatedCount()).isGreaterThanOrEqualTo(4);
    }
}
