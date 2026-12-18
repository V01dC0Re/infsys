package com.infsys.schedule.application;

import com.infsys.common.application.ConflictException;
import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.identity.application.TutorLock;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.schedule.persistence.LessonRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;

/**
 * Доступ к занятиям дня и обновлению чек-листа для модуля подготовки.
 */
@Service
public class SchedulePreparationAdapter {
    private final LessonRepository lessons;
    private final TutorLock tutorLock;
    private final ZoneId zone;

    public SchedulePreparationAdapter(LessonRepository lessons,
                                      TutorLock tutorLock,
                                      @Value("${app.time-zone:Europe/Moscow}") String zone) {
        this.lessons = lessons;
        this.tutorLock = tutorLock;
        this.zone = ZoneId.of(zone);
    }

    @Transactional(readOnly = true)
    public List<Lesson> findActiveLessonsForDate(long tutorId, LocalDate date) {
        var from = date.atStartOfDay(zone).toInstant();
        var to = date.plusDays(1).atStartOfDay(zone).toInstant();
        return lessons.findCalendarLessons(tutorId, from, to).stream()
                .filter(lesson -> lesson.getStatus() != LessonStatus.CANCELLED)
                .toList();
    }

    @Transactional(readOnly = true)
    public Lesson findOwnedLesson(long tutorId, long lessonId) {
        return lessons.findByIdAndTutorId(lessonId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Занятие не найдено: " + lessonId));
    }

    @Transactional
    public Lesson updatePreparation(long tutorId,
                                    long lessonId,
                                    int expectedVersion,
                                    boolean homeworkChecked,
                                    boolean materialsReady,
                                    boolean linksAttached,
                                    boolean homeworkFormulated) {
        tutorLock.lock(tutorId);
        var lesson = lessons.findByIdAndTutorId(lessonId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Занятие не найдено: " + lessonId));
        if (lesson.getStatus() == LessonStatus.CANCELLED) {
            throw new ConflictException("INVALID_STATUS_TRANSITION",
                    "Чек-лист отменённого занятия нельзя изменять");
        }
        if (lesson.getStatus() == LessonStatus.COMPLETED) {
            throw new ConflictException("LESSON_LOCKED",
                    "Чек-лист проведённого занятия зафиксирован");
        }
        if (!Objects.equals(lesson.getVersion(), expectedVersion)) {
            throw new ConflictException("VERSION_CONFLICT",
                    "Занятие было изменено другим запросом. Обновите страницу.");
        }
        lesson.updatePreparation(homeworkChecked, materialsReady, linksAttached, homeworkFormulated, Instant.now());
        return lessons.saveAndFlush(lesson);
    }

    public ZoneId zone() {
        return zone;
    }
}
