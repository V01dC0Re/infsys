package com.infsys.schedule.application;

import com.infsys.common.application.ConflictException;
import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.identity.application.TutorLock;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.schedule.persistence.LessonRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

@Service
public class ScheduleService {
    private static final List<LessonStatus> ACTIVE_STATUSES =
            List.of(LessonStatus.SCHEDULED, LessonStatus.RESCHEDULED);

    private final UserAccountRepository accounts;
    private final LessonRepository lessons;
    private final TutorLock tutorLock;
    private final ZoneId zone;

    public ScheduleService(UserAccountRepository accounts,
                           LessonRepository lessons,
                           TutorLock tutorLock,
                           @Value("${app.time-zone:Europe/Moscow}") String zone) {
        this.accounts = accounts;
        this.lessons = lessons;
        this.tutorLock = tutorLock;
        this.zone = ZoneId.of(zone);
    }

    @Transactional
    public UserAccount lockTutor(long tutorId) {
        return tutorLock.lock(tutorId);
    }

    public void validateInterval(Instant startAt, Instant endAt) {
        if (startAt == null || endAt == null || !endAt.isAfter(startAt)) {
            throw new IllegalArgumentException("Время окончания должно быть позже времени начала");
        }
    }

    /**
     * Проверка «свободно ли время» для генерации повторяющихся серий: там
     * конфликт нужно поймать и просто пропустить занятую дату, а ошибку
     * триггера внутри той же транзакции поймать нельзя — PostgreSQL обрывает
     * транзакцию на первой же ошибке. Обычные создание и перенос занятия эту
     * проверку не вызывают: их отсекает триггер {@code check_lesson_overlap}.
     */
    @Transactional(readOnly = true, noRollbackFor = ConflictException.class)
    public void ensureSlotAvailable(long tutorId,
                                    int bufferMinutes,
                                    Instant startAt,
                                    Instant endAt,
                                    Long excludeLessonId) {
        var buffer = Duration.ofMinutes(bufferMinutes);
        var overlapping = lessons.findOverlappingLessons(
                tutorId,
                ACTIVE_STATUSES,
                startAt.minus(buffer),
                endAt.plus(buffer));
        var hasConflict = overlapping.stream()
                .anyMatch(existing -> !Objects.equals(existing.getId(), excludeLessonId));
        if (hasConflict) {
            throw new ConflictException(
                    "SLOT_CONFLICT",
                    "Выбранное время пересекается с другим занятием (с учётом буфера " + bufferMinutes + " мин)");
        }
    }

    @Transactional(readOnly = true)
    public CalendarQueryResult findCalendarLessons(long tutorId, Instant from, Instant to, boolean includeCancelled) {
        RangeLimits.requireValidRange(from, to, "календаря");
        var tutor = accounts.findById(tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Преподаватель не найден: " + tutorId));
        var loaded = lessons.findCalendarLessons(tutorId, from, to).stream()
                .filter(lesson -> includeCancelled || lesson.getStatus() != LessonStatus.CANCELLED)
                .toList();
        return new CalendarQueryResult(zone.getId(), tutor.getBufferMinutes(), loaded);
    }

    public record CalendarQueryResult(String timeZone, int bufferMinutes, List<Lesson> lessons) {
    }
}
