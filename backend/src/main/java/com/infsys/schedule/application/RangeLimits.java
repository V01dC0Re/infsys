package com.infsys.schedule.application;

import java.time.Duration;
import java.time.Instant;

/**
 * Точная проверка диапазона дат для календарных запросов.
 *
 * <p>Раньше проверка была «{@code Duration.toDays() > 31}», но {@code toDays()}
 * отбрасывает остаток: 31 день и 20 часов давало {@code 31} и проходило
 * проверку. Здесь верхняя граница — строго 31 сутки.
 */
final class RangeLimits {
    static final Duration MAX_RANGE = Duration.ofDays(31);

    private RangeLimits() {
    }

    static void requireValidRange(Instant from, Instant to, String target) {
        if (!to.isAfter(from)) {
            throw new IllegalArgumentException("Конец диапазона должен быть позже начала");
        }
        if (Duration.between(from, to).compareTo(MAX_RANGE) > 0) {
            throw new IllegalArgumentException("Диапазон " + target + " не может превышать 31 день");
        }
    }
}
