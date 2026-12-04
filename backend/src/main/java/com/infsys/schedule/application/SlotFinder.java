package com.infsys.schedule.application;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Подбор свободных интервалов без обращения к БД.
 *
 * <p>Условие занятости повторяет триггер {@code check_lesson_overlap}: занятие
 * занимает интервал, расширенный на буфер с обеих сторон. Поэтому урок,
 * созданный в найденном окне, не нарушит проверку в PostgreSQL.
 */
public class SlotFinder {

    public List<FreeSlot> find(Instant from,
                               Instant to,
                               Duration length,
                               int bufferMinutes,
                               ZoneId zone,
                               LocalTime workStart,
                               LocalTime workEnd,
                               List<FreeSlot> busy) {
        if (!to.isAfter(from)) {
            throw new IllegalArgumentException("Конец диапазона должен быть позже начала");
        }
        if (length.isZero() || length.isNegative()) {
            throw new IllegalArgumentException("Длительность занятия должна быть положительной");
        }
        if (workStart.compareTo(workEnd) >= 0) {
            throw new IllegalArgumentException("Начало рабочего дня должно быть раньше окончания");
        }
        if (bufferMinutes < 0) {
            throw new IllegalArgumentException("Буфер не может быть отрицательным");
        }

        List<FreeSlot> padded = new ArrayList<>(busy.size());
        Duration buffer = Duration.ofMinutes(bufferMinutes);
        for (FreeSlot slot : busy) {
            padded.add(new FreeSlot(slot.startAt().minus(buffer), slot.endAt().plus(buffer)));
        }
        padded.sort(Comparator.comparing(FreeSlot::startAt));

        Instant now = Instant.now();
        List<FreeSlot> result = new ArrayList<>();

        LocalDate firstDay = from.atZone(zone).toLocalDate();
        LocalDate lastDay = to.atZone(zone).toLocalDate();
        for (LocalDate day = firstDay; !day.isAfter(lastDay); day = day.plusDays(1)) {
            Instant dayStart = day.atTime(workStart).atZone(zone).toInstant();
            Instant dayEnd = day.atTime(workEnd).atZone(zone).toInstant();
            Instant lower = max(dayStart, from);
            Instant upper = min(dayEnd, to);
            if (!upper.isAfter(lower)) {
                continue;
            }
            collect(lower, upper, length, padded, now, result);
        }
        return result;
    }

    private void collect(Instant lower,
                         Instant upper,
                         Duration length,
                         List<FreeSlot> padded,
                         Instant now,
                         List<FreeSlot> result) {
        for (FreeSlot gap : gaps(lower, upper, padded)) {
            Instant start = gap.startAt().isAfter(now) ? gap.startAt() : now;
            if (!start.plus(length).isAfter(gap.endAt())) {
                result.add(new FreeSlot(start, gap.endAt()));
            }
        }
    }

    /**
     * Дополнение занятых интервалов до {@code [lower, upper)}.
     */
    private List<FreeSlot> gaps(Instant lower, Instant upper, List<FreeSlot> paddedBusy) {
        List<FreeSlot> gaps = new ArrayList<>();
        Instant cursor = lower;
        for (FreeSlot busy : paddedBusy) {
            if (!busy.endAt().isAfter(cursor)) {
                continue;
            }
            if (!busy.startAt().isBefore(upper)) {
                break;
            }
            Instant busyStart = max(busy.startAt(), cursor);
            if (busyStart.isAfter(cursor)) {
                gaps.add(new FreeSlot(cursor, busyStart));
            }
            cursor = max(cursor, busy.endAt());
            if (!cursor.isBefore(upper)) {
                return gaps;
            }
        }
        if (cursor.isBefore(upper)) {
            gaps.add(new FreeSlot(cursor, upper));
        }
        return gaps;
    }

    private Instant max(Instant left, Instant right) {
        return left.isAfter(right) ? left : right;
    }

    private Instant min(Instant left, Instant right) {
        return left.isBefore(right) ? left : right;
    }
}