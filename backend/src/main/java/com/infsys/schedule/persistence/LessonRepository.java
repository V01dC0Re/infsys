package com.infsys.schedule.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface LessonRepository extends JpaRepository<Lesson, Long> {
    Optional<Lesson> findByIdAndTutorId(long id, long tutorId);
    boolean existsByRecurringRuleIdAndSourceInstanceDate(long recurringRuleId, LocalDate sourceInstanceDate);

    @Query("""
            select lesson from Lesson lesson
            where lesson.tutorId = :tutorId and lesson.startAt < :to and lesson.endAt > :from
            order by lesson.startAt, lesson.id
            """)
    List<Lesson> findCalendarLessons(@Param("tutorId") long tutorId,
                                     @Param("from") Instant from, @Param("to") Instant to);
}