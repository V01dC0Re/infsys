package com.infsys.schedule.application;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SlotFinderTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Moscow");
    private static final LocalTime WORK_START = LocalTime.of(8, 0);
    private static final LocalTime WORK_END = LocalTime.of(23, 0);
    private static final Duration HOUR = Duration.ofHours(1);

    private final SlotFinder finder = new SlotFinder();

    private static Instant at(int hour, int minute) {
        return ZonedDateTime.of(2035, 3, 5, hour, minute, 0, 0, ZONE).toInstant();
    }

    @Test
    void returnsWholeWorkingDayWhenCalendarIsEmpty() {
        List<FreeSlot> slots = finder.find(at(8, 0), at(23, 0), HOUR, 5, ZONE,
                WORK_START, WORK_END, List.of());

        assertThat(slots).hasSize(1);
        assertThat(slots.get(0).startAt()).isEqualTo(at(8, 0));
        assertThat(slots.get(0).endAt()).isEqualTo(at(23, 0));
    }

    @Test
    void splitsDayAroundBusyLessonWithBuffer() {
        List<FreeSlot> slots = finder.find(at(8, 0), at(23, 0), HOUR, 5, ZONE,
                WORK_START, WORK_END, List.of(new FreeSlot(at(10, 0), at(11, 0))));

        assertThat(slots).containsExactly(
                new FreeSlot(at(8, 0), at(9, 55)),
                new FreeSlot(at(11, 5), at(23, 0)));
    }

    @Test
    void excludesCandidateThatLeavesLessThanBuffer() {
        List<FreeSlot> slots = finder.find(at(8, 0), at(12, 0), HOUR, 5, ZONE,
                WORK_START, WORK_END, List.of(new FreeSlot(at(10, 0), at(11, 0))));

        // До занятия остаётся 1 ч 55 мин минус буфер, после — 55 мин, этого мало для часа.
        assertThat(slots).containsExactly(new FreeSlot(at(8, 0), at(9, 55)));
    }

    @Test
    void respectsWorkDayBoundaries() {
        List<FreeSlot> slots = finder.find(at(8, 0), at(23, 0), HOUR, 0, ZONE,
                WORK_START, WORK_END, List.of(new FreeSlot(at(8, 0), at(9, 0)),
                        new FreeSlot(at(22, 0), at(23, 0))));

        assertThat(slots).containsExactly(new FreeSlot(at(9, 0), at(22, 0)));
    }

    @Test
    void rejectsInvertedRange() {
        assertThatThrownBy(() -> finder.find(at(10, 0), at(9, 0), HOUR, 5, ZONE,
                WORK_START, WORK_END, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNonPositiveDuration() {
        assertThatThrownBy(() -> finder.find(at(8, 0), at(23, 0), Duration.ZERO, 5, ZONE,
                WORK_START, WORK_END, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}