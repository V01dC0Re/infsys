package com.infsys.schedule.application;

import java.time.Duration;
import java.time.Instant;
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

        var padded = new ArrayList<FreeSlot>(busy.size());
        var buffer = Duration.ofMinutes(bufferMinutes);
        for (var slot : busy) {
            padded.add(new FreeSlot(slot.startAt().minus(buffer), slot.endAt().plus(buffer)));
        }
        padded.sort(Comparator.comparing(FreeSlot::startAt));

        var now = roundUpToFiveMinutes(Instant.now());
        var result = new ArrayList<FreeSlot>();

        var firstDay = from.atZone(zone).toLocalDate();
        var lastDay = to.atZone(zone).toLocalDate();
        for (var day = firstDay; !day.isAfter(lastDay); day = day.plusDays(1)) {
            var dayStart = day.atTime(workStart).atZone(zone).toInstant();
            var dayEnd = day.atTime(workEnd).atZone(zone).toInstant();
            var lower = max(dayStart, from);
            var upper = min(dayEnd, to);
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
        for (var gap : gaps(lower, upper, padded)) {
            var start = gap.startAt().isAfter(now) ? gap.startAt() : now;
            if (!start.plus(length).isAfter(gap.endAt())) {
                result.add(new FreeSlot(start, gap.endAt()));
            }
        }
    }

    /**
     * Дополнение занятых интервалов до {@code [lower, upper)}.
     */
    private List<FreeSlot> gaps(Instant lower, Instant upper, List<FreeSlot> paddedBusy) {
        var gaps = new ArrayList<FreeSlot>();
        var cursor = lower;
        for (var busy : paddedBusy) {
            if (!busy.endAt().isAfter(cursor)) {
                continue;
            }
            if (!busy.startAt().isBefore(upper)) {
                break;
            }
            var busyStart = max(busy.startAt(), cursor);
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

    /**
     * Округляет момент вверх до пяти минут, чтобы «сейчас» не давало окна вида 11:14.
     */
    private Instant roundUpToFiveMinutes(Instant instant) {
        long fiveMinutes = 300;
        long seconds = instant.getEpochSecond();
        long remainder = seconds % fiveMinutes;
        return remainder == 0 ? instant : Instant.ofEpochSecond(seconds + (fiveMinutes - remainder));
    }
}