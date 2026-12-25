package com.infsys.schedule.application;

import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.LessonRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
public class SlotFinderService {
    private final UserAccountRepository accounts;
    private final LessonRepository lessons;
    private final SlotFinder finder = new SlotFinder();
    private final ZoneId zone;
    private final LocalTime workStart;
    private final LocalTime workEnd;

    public SlotFinderService(UserAccountRepository accounts,
                             LessonRepository lessons,
                             @Value("${app.time-zone:Europe/Moscow}") String zone,
                             @Value("${app.work-day-start:08:00}") String workStart,
                             @Value("${app.work-day-end:23:00}") String workEnd) {
        this.accounts = accounts;
        this.lessons = lessons;
        this.zone = ZoneId.of(zone);
        this.workStart = LocalTime.parse(workStart);
        this.workEnd = LocalTime.parse(workEnd);
    }

    @Transactional(readOnly = true)
    public SlotSearchResult search(long tutorId, Instant from, Instant to, Duration length, Long excludeLessonId) {
        return search(tutorId, from, to, length, excludeLessonId, null);
    }

    @Transactional(readOnly = true)
    public SlotSearchResult search(long tutorId, Instant from, Instant to, Duration length,
                                   Long excludeLessonId, Integer requestedBufferMinutes) {
        RangeLimits.requireValidRange(from, to, "поиска");
        if (requestedBufferMinutes != null && (requestedBufferMinutes < 0 || requestedBufferMinutes > 1440)) {
            throw new IllegalArgumentException("Пауза между занятиями должна быть от 0 до 1440 минут");
        }
        var tutor = accounts.findById(tutorId)
                .orElseThrow(() -> new IllegalArgumentException("Преподаватель не найден"));

        int requiredBuffer = tutor.getBufferMinutes();
        int effectiveBuffer = requestedBufferMinutes == null ? requiredBuffer
                : Math.max(requiredBuffer, requestedBufferMinutes);
        var buffer = Duration.ofMinutes(effectiveBuffer);
        var busy = new ArrayList<FreeSlot>();
        for (var lesson : lessons.findCalendarLessons(tutorId, from.minus(buffer), to.plus(buffer))) {
            if (excludeLessonId != null && Objects.equals(lesson.getId(), excludeLessonId)) {
                continue;
            }
            if (lesson.getStatus() == LessonStatus.SCHEDULED || lesson.getStatus() == LessonStatus.RESCHEDULED) {
                busy.add(new FreeSlot(lesson.getStartAt(), lesson.getEndAt()));
            }
        }
        var slots = finder.find(from, to, length, effectiveBuffer, zone, workStart, workEnd, busy);
        return new SlotSearchResult(zone.getId(), effectiveBuffer, workStart, workEnd, slots);
    }

    public record SlotSearchResult(String timeZone, int bufferMinutes, LocalTime workStart, LocalTime workEnd,
                                   List<FreeSlot> slots) {
    }
}
