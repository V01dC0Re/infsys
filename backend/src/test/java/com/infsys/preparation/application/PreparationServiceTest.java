package com.infsys.preparation.application;

import com.infsys.common.application.ConflictException;
import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.identity.application.TutorLock;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.schedule.application.SchedulePreparationAdapter;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.schedule.persistence.LessonRepository;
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
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PreparationServiceTest {
    private static final long TUTOR_ID = 1L;
    private static final ZoneId ZONE = ZoneId.of("Europe/Moscow");

    @Mock private LessonRepository lessons;
    @Mock private TutorLock tutorLock;
    @Mock private StudentService studentService;
    @Mock private StudentCourseService courseService;

    private PreparationService service;

    @BeforeEach
    void setUp() {
        var adapter = new SchedulePreparationAdapter(lessons, tutorLock, "Europe/Moscow");
        service = new PreparationService(adapter, studentService, courseService);
    }

    @Test
    void computesDailyReadinessAndFiltersCancelled() {
        var date = LocalDate.of(2035, 3, 5);
        var lesson1 = new Lesson(TUTOR_ID, 10L,
                date.atTime(10, 0).atZone(ZONE).toInstant(),
                date.atTime(11, 0).atZone(ZONE).toInstant());
        ReflectionTestUtils.setField(lesson1, "id", 101L);
        ReflectionTestUtils.setField(lesson1, "version", 0);
        lesson1.updatePreparation(true, true, false, false, Instant.now());

        var cancelled = new Lesson(TUTOR_ID, 10L,
                date.atTime(12, 0).atZone(ZONE).toInstant(),
                date.atTime(13, 0).atZone(ZONE).toInstant());
        ReflectionTestUtils.setField(cancelled, "id", 102L);
        cancelled.setStatus(LessonStatus.CANCELLED);

        when(lessons.findCalendarLessons(eq(TUTOR_ID), any(), any())).thenReturn(List.of(lesson1, cancelled));
        when(studentService.findMapByIds(eq(TUTOR_ID), anyCollection()))
                .thenReturn(Map.of(10L, new StudentSummary(10L, "Анна", null, null)));
        when(courseService.findTopicsByClassIds(List.of(101L)))
                .thenReturn(Map.of(101L, List.of(new LessonTopicSummary(5L, "Уравнения", 0, (short) 0, false))));

        var daily = service.getDailyPreparation(TUTOR_ID, date);

        assertThat(daily.totalLessons()).isEqualTo(1);
        assertThat(daily.completedChecks()).isEqualTo(2);
        assertThat(daily.totalChecks()).isEqualTo(4);
        assertThat(daily.readinessPercent()).isEqualTo(50);
        assertThat(daily.lessons().get(0).topics()).hasSize(1);
    }

    @Test
    void updatesChecklistAndRejectsCompletedOrStaleVersion() {
        var lesson = new Lesson(TUTOR_ID, 10L, Instant.now().plusSeconds(3600), Instant.now().plusSeconds(7200));
        ReflectionTestUtils.setField(lesson, "id", 101L);
        ReflectionTestUtils.setField(lesson, "version", 1);

        when(tutorLock.lock(TUTOR_ID)).thenReturn(new UserAccount("t@e.t", "h"));
        when(lessons.findByIdAndTutorId(101L, TUTOR_ID)).thenReturn(Optional.of(lesson));
        when(lessons.saveAndFlush(lesson)).thenAnswer(inv -> {
            ReflectionTestUtils.setField(lesson, "version", 2);
            return lesson;
        });
        when(studentService.requireOwned(TUTOR_ID, 10L))
                .thenReturn(new StudentSummary(10L, "Анна", null, null));
        when(courseService.findTopicsForClass(101L)).thenReturn(List.of());

        var updated = service.updateChecklist(TUTOR_ID, 101L, 1, true, true, true, false);
        assertThat(updated.completedCount()).isEqualTo(3);
        assertThat(updated.version()).isEqualTo(2);
        assertThat(updated.preparationUpdatedAt()).isNotNull();

        assertThatThrownBy(() -> service.updateChecklist(TUTOR_ID, 101L, 1, true, true, true, true))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("VERSION_CONFLICT");

        lesson.setStatus(LessonStatus.COMPLETED);
        assertThatThrownBy(() -> service.updateChecklist(TUTOR_ID, 101L, 2, true, true, true, true))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("LESSON_LOCKED");
    }
}
