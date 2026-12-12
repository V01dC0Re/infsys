package com.infsys.schedule.application;

import com.infsys.common.application.ConflictException;
import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.LessonTopicsQueryService;
import com.infsys.identity.application.TutorLock;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.schedule.persistence.LessonCancellation;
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
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LessonApplicationServiceTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Moscow");
    private static final long TUTOR_ID = 1L;
    private static final long STUDENT_ID = 10L;

    @Mock private UserAccountRepository accounts;
    @Mock private LessonRepository lessons;
    @Mock private LessonCancellation lessonCancellation;
    @Mock private StudentService studentService;
    @Mock private LessonTopicsQueryService topicsQueryService;

    private LessonApplicationService service;
    private UserAccount tutor;

    private static Instant at(int day, int hour, int minute) {
        return ZonedDateTime.of(2035, 3, day, hour, minute, 0, 0, ZONE).toInstant();
    }

    @BeforeEach
    void setUp() {
        var tutorLock = new TutorLock(accounts);
        var scheduleService = new ScheduleService(accounts, lessons, tutorLock, "Europe/Moscow");
        service = new LessonApplicationService(scheduleService, lessons, lessonCancellation,
                studentService, topicsQueryService);
        tutor = new UserAccount("tutor@example.test", "hash");
        ReflectionTestUtils.setField(tutor, "id", TUTOR_ID);
        tutor.setBufferMinutes(5);
    }

    @Test
    void getCalendarFiltersCancelledByDefaultAndLoadsStudentsAndTopics() {
        var from = at(5, 0, 0);
        var to = at(12, 0, 0);
        var scheduled = lesson(101L, STUDENT_ID, at(5, 10, 0), at(5, 11, 0), LessonStatus.SCHEDULED, 0);
        var cancelled = lesson(102L, STUDENT_ID, at(6, 10, 0), at(6, 11, 0), LessonStatus.CANCELLED, 1);

        when(accounts.findById(TUTOR_ID)).thenReturn(Optional.of(tutor));
        when(lessons.findCalendarLessons(TUTOR_ID, from, to)).thenReturn(List.of(scheduled, cancelled));
        when(studentService.findMapByIds(eq(TUTOR_ID), anyCollection()))
                .thenReturn(Map.of(STUDENT_ID, new StudentSummary(STUDENT_ID, "Анна", null, null)));
        var topic = new LessonTopicSummary(50L, "Линейные уравнения", 0, (short) 0, false);
        when(topicsQueryService.findTopicsByLessonIds(List.of(101L)))
                .thenReturn(Map.of(101L, List.of(topic)));

        var defaultCalendar = service.getCalendar(TUTOR_ID, from, to, false);
        assertThat(defaultCalendar.bufferMinutes()).isEqualTo(5);
        assertThat(defaultCalendar.lessons()).hasSize(1);
        assertThat(defaultCalendar.lessons().get(0).studentName()).isEqualTo("Анна");
        assertThat(defaultCalendar.lessons().get(0).topics()).containsExactly(topic);

        when(topicsQueryService.findTopicsByLessonIds(List.of(101L, 102L)))
                .thenReturn(Map.of(101L, List.of(topic)));
        var withCancelled = service.getCalendar(TUTOR_ID, from, to, true);
        assertThat(withCancelled.lessons()).hasSize(2);
    }

    @Test
    void createLessonSavesScheduledLessonWhenSlotIsFree() {
        var start = at(5, 10, 0);
        var end = at(5, 11, 0);
        when(accounts.findByIdForUpdate(TUTOR_ID)).thenReturn(Optional.of(tutor));
        when(studentService.requireOwned(TUTOR_ID, STUDENT_ID))
                .thenReturn(new StudentSummary(STUDENT_ID, "Анна", "Иванова", null));
        when(lessons.findOverlappingLessons(eq(TUTOR_ID), anyCollection(),
                eq(start.minusSeconds(300)), eq(end.plusSeconds(300)))).thenReturn(List.of());
        when(lessons.saveAndFlush(any(Lesson.class))).thenAnswer(invocation -> {
            Lesson saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 200L);
            ReflectionTestUtils.setField(saved, "version", 0);
            return saved;
        });

        var created = service.createLesson(TUTOR_ID, STUDENT_ID, start, end);

        assertThat(created.id()).isEqualTo(200L);
        assertThat(created.status()).isEqualTo(LessonStatus.SCHEDULED);
        assertThat(created.studentName()).isEqualTo("Анна Иванова");
        assertThat(created.version()).isZero();
    }

    @Test
    void createLessonRejectsBufferOverlapWithSlotConflict() {
        var start = at(5, 11, 2);
        var end = at(5, 12, 2);
        var existing = lesson(101L, STUDENT_ID, at(5, 10, 0), at(5, 11, 0), LessonStatus.SCHEDULED, 0);
        when(accounts.findByIdForUpdate(TUTOR_ID)).thenReturn(Optional.of(tutor));
        when(studentService.requireOwned(TUTOR_ID, STUDENT_ID))
                .thenReturn(new StudentSummary(STUDENT_ID, "Анна", null, null));
        when(lessons.findOverlappingLessons(eq(TUTOR_ID), anyCollection(),
                eq(start.minusSeconds(300)), eq(end.plusSeconds(300)))).thenReturn(List.of(existing));

        assertThatThrownBy(() -> service.createLesson(TUTOR_ID, STUDENT_ID, start, end))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("SLOT_CONFLICT");

        verify(lessons, never()).saveAndFlush(any());
    }

    @Test
    void createLessonRejectsUnownedStudent() {
        when(accounts.findByIdForUpdate(TUTOR_ID)).thenReturn(Optional.of(tutor));
        when(studentService.requireOwned(TUTOR_ID, 999L))
                .thenThrow(new ResourceNotFoundException("Ученик не найден: 999"));

        assertThatThrownBy(() -> service.createLesson(TUTOR_ID, 999L, at(5, 10, 0), at(5, 11, 0)))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void rescheduleLessonMovesIntervalAndIgnoresSelfOverlap() {
        var current = lesson(101L, STUDENT_ID, at(5, 10, 0), at(5, 11, 0), LessonStatus.SCHEDULED, 0);
        var newStart = at(5, 10, 30);
        var newEnd = at(5, 11, 30);
        when(accounts.findByIdForUpdate(TUTOR_ID)).thenReturn(Optional.of(tutor));
        when(lessons.findByIdAndTutorId(101L, TUTOR_ID)).thenReturn(Optional.of(current));
        when(lessons.findOverlappingLessons(eq(TUTOR_ID), anyCollection(),
                eq(newStart.minusSeconds(300)), eq(newEnd.plusSeconds(300)))).thenReturn(List.of(current));
        when(lessons.saveAndFlush(current)).thenAnswer(invocation -> {
            ReflectionTestUtils.setField(current, "version", 1);
            return current;
        });
        when(studentService.requireOwned(TUTOR_ID, STUDENT_ID))
                .thenReturn(new StudentSummary(STUDENT_ID, "Анна", null, null));
        var topic = new LessonTopicSummary(50L, "Линейные уравнения", 0, (short) 0, false);
        when(topicsQueryService.findTopicsForLesson(101L)).thenReturn(List.of(topic));

        var result = service.rescheduleLesson(TUTOR_ID, 101L, 0, newStart, newEnd);

        assertThat(result.status()).isEqualTo(LessonStatus.RESCHEDULED);
        assertThat(result.startAt()).isEqualTo(newStart);
        assertThat(result.endAt()).isEqualTo(newEnd);
        assertThat(result.version()).isEqualTo(1);
        assertThat(result.topics()).containsExactly(topic);
    }

    @Test
    void rescheduleLessonRejectsVersionMismatchAndCompletedStatus() {
        var current = lesson(101L, STUDENT_ID, at(5, 10, 0), at(5, 11, 0), LessonStatus.SCHEDULED, 2);
        when(accounts.findByIdForUpdate(TUTOR_ID)).thenReturn(Optional.of(tutor));
        when(lessons.findByIdAndTutorId(101L, TUTOR_ID)).thenReturn(Optional.of(current));

        assertThatThrownBy(() -> service.rescheduleLesson(TUTOR_ID, 101L, 1, at(5, 12, 0), at(5, 13, 0)))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("VERSION_CONFLICT");

        current.setStatus(LessonStatus.COMPLETED);
        assertThatThrownBy(() -> service.rescheduleLesson(TUTOR_ID, 101L, 2, at(5, 12, 0), at(5, 13, 0)))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("INVALID_STATUS_TRANSITION");
    }

    @Test
    void cancelLessonInvokesDatabaseReassignAndIsIdempotentWhenAlreadyCancelled() {
        var current = lesson(101L, STUDENT_ID, at(5, 10, 0), at(5, 11, 0), LessonStatus.SCHEDULED, 0);
        var cancelled = lesson(101L, STUDENT_ID, at(5, 10, 0), at(5, 11, 0), LessonStatus.CANCELLED, 1);

        when(accounts.findByIdForUpdate(TUTOR_ID)).thenReturn(Optional.of(tutor));
        when(lessons.findByIdAndTutorId(101L, TUTOR_ID))
                .thenReturn(Optional.of(current))
                .thenReturn(Optional.of(cancelled));
        when(studentService.requireOwned(TUTOR_ID, STUDENT_ID))
                .thenReturn(new StudentSummary(STUDENT_ID, "Анна", null, null));
        when(topicsQueryService.findTopicsForLesson(101L)).thenReturn(List.of());

        var result = service.cancelLesson(TUTOR_ID, 101L, 0);

        assertThat(result.status()).isEqualTo(LessonStatus.CANCELLED);
        assertThat(result.version()).isEqualTo(1);
        verify(lessonCancellation).cancelAndReassign(TUTOR_ID, 101L);

        when(lessons.findByIdAndTutorId(101L, TUTOR_ID)).thenReturn(Optional.of(cancelled));
        var secondResult = service.cancelLesson(TUTOR_ID, 101L, 0);
        assertThat(secondResult.status()).isEqualTo(LessonStatus.CANCELLED);
        verify(lessonCancellation).cancelAndReassign(TUTOR_ID, 101L);
    }

    @Test
    void completeLessonTransitionsScheduledToCompletedAndRejectsCancelled() {
        var current = lesson(101L, STUDENT_ID, at(5, 10, 0), at(5, 11, 0), LessonStatus.SCHEDULED, 0);
        when(accounts.findByIdForUpdate(TUTOR_ID)).thenReturn(Optional.of(tutor));
        when(lessons.findByIdAndTutorId(101L, TUTOR_ID)).thenReturn(Optional.of(current));
        when(lessons.saveAndFlush(current)).thenAnswer(invocation -> {
            ReflectionTestUtils.setField(current, "version", 1);
            return current;
        });
        when(studentService.requireOwned(TUTOR_ID, STUDENT_ID))
                .thenReturn(new StudentSummary(STUDENT_ID, "Анна", null, null));
        when(topicsQueryService.findTopicsForLesson(101L)).thenReturn(List.of());

        var completed = service.completeLesson(TUTOR_ID, 101L, 0);
        assertThat(completed.status()).isEqualTo(LessonStatus.COMPLETED);
        assertThat(completed.version()).isEqualTo(1);

        var cancelled = lesson(102L, STUDENT_ID, at(6, 10, 0), at(6, 11, 0), LessonStatus.CANCELLED, 1);
        when(lessons.findByIdAndTutorId(102L, TUTOR_ID)).thenReturn(Optional.of(cancelled));
        assertThatThrownBy(() -> service.completeLesson(TUTOR_ID, 102L, 1))
                .isInstanceOf(ConflictException.class)
                .extracting(e -> ((ConflictException) e).getCode())
                .isEqualTo("INVALID_STATUS_TRANSITION");
    }

    private static Lesson lesson(long id, long studentId, Instant start, Instant end, LessonStatus status, int version) {
        var lesson = new Lesson(TUTOR_ID, studentId, start, end);
        ReflectionTestUtils.setField(lesson, "id", id);
        ReflectionTestUtils.setField(lesson, "version", version);
        lesson.setStatus(status);
        return lesson;
    }
}
