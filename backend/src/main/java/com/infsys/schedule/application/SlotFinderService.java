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
    public List<FreeSlot> find(long tutorId, Instant from, Instant to, Duration length) {
        return search(tutorId, from, to, length, null).slots();
    }

    @Transactional(readOnly = true)
    public SlotSearchResult search(long tutorId, Instant from, Instant to, Duration length, Long excludeLessonId) {
        if (!to.isAfter(from)) {
            throw new IllegalArgumentException("Конец диапазона должен быть позже начала");
        }
        if (Duration.between(from, to).toDays() > 31) {
            throw new IllegalArgumentException("Диапазон поиска не может превышать 31 день");
        }
        var tutor = accounts.findById(tutorId)
                .orElseThrow(() -> new IllegalArgumentException("Преподаватель не найден"));

        var buffer = Duration.ofMinutes(tutor.getBufferMinutes());
        var busy = new ArrayList<FreeSlot>();
        for (var lesson : lessons.findCalendarLessons(tutorId, from.minus(buffer), to.plus(buffer))) {
            if (excludeLessonId != null && Objects.equals(lesson.getId(), excludeLessonId)) {
                continue;
            }
            if (lesson.getStatus() == LessonStatus.SCHEDULED || lesson.getStatus() == LessonStatus.RESCHEDULED) {
                busy.add(new FreeSlot(lesson.getStartAt(), lesson.getEndAt()));
            }
        }
        var slots = finder.find(from, to, length, tutor.getBufferMinutes(), zone, workStart, workEnd, busy);
        return new SlotSearchResult(zone.getId(), tutor.getBufferMinutes(), workStart, workEnd, slots);
    }

    public ZoneId zone() {
        return zone;
    }

    public record SlotSearchResult(String timeZone, int bufferMinutes, LocalTime workStart, LocalTime workEnd,
                                   List<FreeSlot> slots) {
    }
}
