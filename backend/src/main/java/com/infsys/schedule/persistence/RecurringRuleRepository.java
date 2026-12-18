package com.infsys.schedule.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;

public interface RecurringRuleRepository extends JpaRepository<RecurringRule, Long> {
    List<RecurringRule> findByStudentIdOrderByDayOfWeekAscLocalTimeAsc(long studentId);
    List<RecurringRule> findByStudentIdInOrderByDayOfWeekAscLocalTimeAscIdAsc(Collection<Long> studentIds);
    List<RecurringRule> findByEndsOnIsNullOrEndsOnGreaterThanEqual(LocalDate date);
}
