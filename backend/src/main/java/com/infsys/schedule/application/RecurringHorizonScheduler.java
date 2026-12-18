package com.infsys.schedule.application;

import com.infsys.schedule.persistence.RecurringRuleRepository;
import com.infsys.students.application.StudentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Периодически продлевает горизонт генерации регулярных занятий.
 */
@Component
public class RecurringHorizonScheduler {
    private static final Logger log = LoggerFactory.getLogger(RecurringHorizonScheduler.class);

    private final RecurringRuleRepository rules;
    private final StudentService studentService;
    private final RecurringRuleService recurringRuleService;
    private final ZoneId defaultZone;

    public RecurringHorizonScheduler(RecurringRuleRepository rules,
                                     StudentService studentService,
                                     RecurringRuleService recurringRuleService,
                                     @Value("${app.time-zone:Europe/Moscow}") String defaultZone) {
        this.rules = rules;
        this.studentService = studentService;
        this.recurringRuleService = recurringRuleService;
        this.defaultZone = ZoneId.of(defaultZone);
    }

    @Scheduled(fixedDelayString = "PT6H", initialDelayString = "PT2M")
    public void extendAllActiveRules() {
        var today = LocalDate.now(defaultZone);
        for (var rule : rules.findByEndsOnIsNullOrEndsOnGreaterThanEqual(today)) {
            studentService.findTutorIdByStudentId(rule.getStudentId()).ifPresent(tutorId -> {
                try {
                    recurringRuleService.extendRule(tutorId, rule.getId());
                } catch (Exception ex) {
                    log.warn("Не удалось продлить правило {}: {}", rule.getId(), ex.getMessage());
                }
            });
        }
    }
}
