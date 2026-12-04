package com.infsys.schedule.application;

import java.time.Duration;
import java.time.Instant;

/**
 * Свободный интервал. Правая граница не включается.
 */
public record FreeSlot(Instant startAt, Instant endAt) {
    public FreeSlot {
        if (!endAt.isAfter(startAt)) {
            throw new IllegalArgumentException("Конец интервала должен быть позже начала");
        }
    }

    public long minutes() {
        return Duration.between(startAt, endAt).toMinutes();
    }
}