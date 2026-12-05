package com.infsys.schedule.application;

import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.schedule.persistence.LessonRepository;
import com.infsys.students.persistence.StudentProfileRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class SlotFinderService {
    private final UserAccountRepository accounts;
    private final LessonRepository lessons;
    private final StudentProfileRepository students;
    private final SlotFinder finder = new SlotFinder();
    private final ZoneId zone;
    private final LocalTime workStart;
    private final LocalTime workEnd;

    public SlotFinderService(UserAccountRepository accounts,
                             LessonRepository lessons,
                             StudentProfileRepository students,
                             @Value("${app.time-zone:Europe/Moscow}") String zone,
                             @Value("${app.work-day-start:08:00}") String workStart,
                             @Value("${app.work-day-end:23:00}") String workEnd) {
        this.accounts = accounts;
        this.lessons = lessons;
        this.students = students;
        this.zone = ZoneId.of(zone);
        this.workStart = LocalTime.parse(workStart);
        this.workEnd = LocalTime.parse(workEnd);
    }

    @Transactional(readOnly = true)
    public SlotSearchResult find(long tutorId, Instant from, Instant to, Duration length) {
        if (Duration.between(from, to).toDays() > 31) {
            throw new IllegalArgumentException("Диапазон поиска не может превышать 31 день");
        }
        var tutor = accounts.findById(tutorId)
                .orElseThrow(() -> new IllegalArgumentException("Преподаватель не найден"));

        var active = new ArrayList<Lesson>();
        for (var lesson : lessons.findCalendarLessons(tutorId, from, to)) {
            if (lesson.getStatus() == LessonStatus.SCHEDULED || lesson.getStatus() == LessonStatus.RESCHEDULED) {
                active.add(lesson);
            }
        }

        var names = studentNames(active);
        var busy = new ArrayList<FreeSlot>();
        var occupied = new ArrayList<BusySlot>();
        for (var lesson : active) {
            busy.add(new FreeSlot(lesson.getStartAt(), lesson.getEndAt()));
            occupied.add(new BusySlot(lesson.getStartAt(), lesson.getEndAt(),
                    names.getOrDefault(lesson.getStudentId(), "Ученик")));
        }

        var free = finder.find(from, to, length, tutor.getBufferMinutes(), zone, workStart, workEnd, busy);
        return new SlotSearchResult(free, occupied, tutor.getBufferMinutes(), workStart, workEnd);
    }

    private Map<Long, String> studentNames(List<Lesson> lessons) {
        var ids = lessons.stream().map(lesson -> lesson.getStudentId()).distinct().toList();
        return students.findAllById(ids).stream()
                .collect(Collectors.toMap(profile -> profile.getId(), profile -> profile.getFirstName(), (a, b) -> a));
    }

    public record SlotSearchResult(List<FreeSlot> free, List<BusySlot> busy, int bufferMinutes,
                                   LocalTime workStart, LocalTime workEnd) {
    }

    public record BusySlot(Instant startAt, Instant endAt, String studentName) {
    }

    public ZoneId zone() {
        return zone;
    }
}