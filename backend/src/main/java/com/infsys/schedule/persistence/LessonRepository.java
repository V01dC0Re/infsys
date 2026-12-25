package com.infsys.schedule.persistence;

import com.infsys.schedule.domain.LessonStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface LessonRepository extends JpaRepository<Lesson, Long> {
    Optional<Lesson> findByIdAndTutorId(long id, long tutorId);
    List<Lesson> findByTutorIdAndIdIn(long tutorId, Collection<Long> ids);
    boolean existsByRecurringRuleIdAndSourceInstanceDate(long recurringRuleId, LocalDate sourceInstanceDate);

    List<Lesson> findByTutorIdAndRecurringRuleIdAndStatusInAndStartAtAfterOrderByStartAtAsc(
            long tutorId, long recurringRuleId, Collection<LessonStatus> statuses, Instant after);

    List<Lesson> findByTutorIdAndStatusInAndEndAtAfterOrderByStartAtAsc(
            long tutorId, Collection<LessonStatus> statuses, Instant after);

    @Query("""
            select lesson from Lesson lesson
            where lesson.tutorId = :tutorId and lesson.startAt < :to and lesson.endAt > :from
            order by lesson.startAt, lesson.id
            """)
    List<Lesson> findCalendarLessons(@Param("tutorId") long tutorId,
                                     @Param("from") Instant from, @Param("to") Instant to);

    @Query("""
            select lesson from Lesson lesson
            where lesson.tutorId = :tutorId and lesson.studentId = :studentId
              and lesson.startAt < :to
              and lesson.endAt > :from
            order by lesson.startAt, lesson.id
            """)
    List<Lesson> findStudentCalendarLessons(@Param("tutorId") long tutorId,
                                            @Param("studentId") long studentId,
                                            @Param("from") Instant from, @Param("to") Instant to);

    @Query("""
            select lesson from Lesson lesson
            where lesson.tutorId = :tutorId
              and lesson.studentId = :studentId
              and lesson.status in :statuses
              and lesson.endAt > :after
            order by lesson.startAt, lesson.id
            """)
    List<Lesson> findUpcomingStudentLessons(@Param("tutorId") long tutorId,
                                            @Param("studentId") long studentId,
                                            @Param("statuses") Collection<LessonStatus> statuses,
                                            @Param("after") Instant after);

    @Query("""
            select lesson from Lesson lesson
            where lesson.tutorId = :tutorId
              and lesson.status in :statuses
              and lesson.startAt < :paddedEnd
              and lesson.endAt > :paddedStart
            order by lesson.startAt, lesson.id
            """)
    List<Lesson> findOverlappingLessons(@Param("tutorId") long tutorId,
                                        @Param("statuses") Collection<LessonStatus> statuses,
                                        @Param("paddedStart") Instant paddedStart,
                                        @Param("paddedEnd") Instant paddedEnd);
}
