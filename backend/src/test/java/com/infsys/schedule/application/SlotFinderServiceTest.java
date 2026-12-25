package com.infsys.schedule.application;

import com.infsys.identity.persistence.UserAccount;
import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.schedule.persistence.LessonRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SlotFinderServiceTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Moscow");

    @Mock private UserAccountRepository accounts;
    @Mock private LessonRepository lessons;

    private static Instant at(int hour, int minute) {
        return ZonedDateTime.of(2035, 3, 5, hour, minute, 0, 0, ZONE).toInstant();
    }

    @Test
    void customBufferExpandsSearchButCannotReduceRequiredBuffer() {
        var service = new SlotFinderService(accounts, lessons, "Europe/Moscow", "08:00", "23:00");
        var tutor = new UserAccount("tutor@example.test", "hash");
        var busy = new Lesson(1L, 10L, at(8, 0), at(9, 0));
        when(accounts.findById(1L)).thenReturn(Optional.of(tutor));
        when(lessons.findCalendarLessons(1L, at(8, 40), at(12, 20))).thenReturn(List.of(busy));
        when(lessons.findCalendarLessons(1L, at(8, 55), at(12, 5))).thenReturn(List.of(busy));

        var custom = service.search(1L, at(9, 0), at(12, 0), Duration.ofHours(1), null, 20);
        assertThat(custom.bufferMinutes()).isEqualTo(20);
        assertThat(custom.slots()).containsExactly(new FreeSlot(at(9, 20), at(12, 0)));

        var zero = service.search(1L, at(9, 0), at(12, 0), Duration.ofHours(1), null, 0);
        assertThat(zero.bufferMinutes()).isEqualTo(5);
        assertThat(zero.slots()).containsExactly(new FreeSlot(at(9, 5), at(12, 0)));
        assertThat(tutor.getBufferMinutes()).isEqualTo(5);
    }

    @Test
    void rejectsBufferOutsideSupportedRange() {
        var service = new SlotFinderService(accounts, lessons, "Europe/Moscow", "08:00", "23:00");
        for (int invalid : new int[]{-1, 1441}) {
            assertThatThrownBy(() -> service.search(1L, at(9, 0), at(12, 0), Duration.ofHours(1), null, invalid))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void excludesTargetLessonAndCancelledLessonsAndFetchesBufferBoundary() {
        var service = new SlotFinderService(accounts, lessons, "Europe/Moscow", "08:00", "23:00");
        var tutor = new UserAccount("tutor@example.test", "hash");
        ReflectionTestUtils.setField(tutor, "id", 1L);
        tutor.setBufferMinutes(5);
        when(accounts.findById(1L)).thenReturn(Optional.of(tutor));

        var targetLesson = new Lesson(1L, 10L, at(10, 0), at(11, 0));
        ReflectionTestUtils.setField(targetLesson, "id", 100L);

        var cancelledLesson = new Lesson(1L, 10L, at(14, 0), at(15, 0));
        ReflectionTestUtils.setField(cancelledLesson, "id", 101L);
        cancelledLesson.setStatus(LessonStatus.CANCELLED);

        var from = at(8, 0);
        var to = at(23, 0);
        when(lessons.findCalendarLessons(1L, from.minus(Duration.ofMinutes(5)), to.plus(Duration.ofMinutes(5))))
                .thenReturn(List.of(targetLesson, cancelledLesson));

        var result = service.search(1L, from, to, Duration.ofHours(1), 100L);

        assertThat(result.bufferMinutes()).isEqualTo(5);
        assertThat(result.slots()).containsExactly(new FreeSlot(at(8, 0), at(23, 0)));
        verify(lessons).findCalendarLessons(eq(1L), eq(from.minus(Duration.ofMinutes(5))),
                eq(to.plus(Duration.ofMinutes(5))));
    }
}
