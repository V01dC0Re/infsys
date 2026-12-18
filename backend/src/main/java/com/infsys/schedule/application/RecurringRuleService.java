package com.infsys.schedule.application;

import com.infsys.common.application.ConflictException;
import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.identity.application.TutorLock;
import com.infsys.schedule.domain.LessonStatus;
import com.infsys.schedule.domain.RecurrenceType;
import com.infsys.schedule.persistence.Lesson;
import com.infsys.schedule.persistence.LessonCancellation;
import com.infsys.schedule.persistence.LessonRepository;
import com.infsys.schedule.persistence.RecurringRule;
import com.infsys.schedule.persistence.RecurringRuleRepository;
import com.infsys.students.application.StudentService;
import com.infsys.students.application.StudentSummary;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class RecurringRuleService {
    private static final List<LessonStatus> ACTIVE_STATUSES =
            List.of(LessonStatus.SCHEDULED, LessonStatus.RESCHEDULED);

    private final RecurringRuleRepository rules;
    private final LessonRepository lessons;
    private final LessonCancellation lessonCancellation;
    private final ScheduleService scheduleService;
    private final StudentService studentService;
    private final StudentCourseService courseService;
    private final TutorLock tutorLock;
    private final ZoneId defaultZone;
    private final int horizonDays;

    public RecurringRuleService(RecurringRuleRepository rules,
                                LessonRepository lessons,
                                LessonCancellation lessonCancellation,
                                ScheduleService scheduleService,
                                StudentService studentService,
                                StudentCourseService courseService,
                                TutorLock tutorLock,
                                @Value("${app.time-zone:Europe/Moscow}") String defaultZone,
                                @Value("${app.recurring-horizon-days:90}") int horizonDays) {
        this.rules = rules;
        this.lessons = lessons;
        this.lessonCancellation = lessonCancellation;
        this.scheduleService = scheduleService;
        this.studentService = studentService;
        this.courseService = courseService;
        this.tutorLock = tutorLock;
        this.defaultZone = ZoneId.of(defaultZone);
        this.horizonDays = Math.max(7, horizonDays);
    }

    @Transactional(readOnly = true)
    public List<RecurringRuleView> listRules(long tutorId, Long studentId) {
        List<RecurringRule> loaded;
        Map<Long, String> studentNames;
        if (studentId != null) {
            var student = studentService.requireOwned(tutorId, studentId);
            loaded = rules.findByStudentIdOrderByDayOfWeekAscLocalTimeAsc(studentId);
            studentNames = Map.of(studentId, student.displayName());
        } else {
            var students = studentService.listForTutor(tutorId);
            if (students.isEmpty()) {
                return List.of();
            }
            studentNames = students.stream()
                    .collect(Collectors.toMap(StudentSummary::id, StudentSummary::displayName));
            loaded = rules.findByStudentIdInOrderByDayOfWeekAscLocalTimeAscIdAsc(studentNames.keySet());
        }
        var courseIds = loaded.stream()
                .map(RecurringRule::getCourseId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        var courseTitles = courseService.resolveCourseTitles(courseIds);
        return loaded.stream()
                .map(rule -> toView(
                        rule,
                        studentNames.getOrDefault(rule.getStudentId(), "Ученик #" + rule.getStudentId()),
                        rule.getCourseId() != null ? courseTitles.get(rule.getCourseId()) : null))
                .toList();
    }

    @Transactional
    public CreateRuleResult createRule(long tutorId,
                                       long studentId,
                                       short dayOfWeek,
                                       LocalTime localTime,
                                       String timezone,
                                       int durationMinutes,
                                       LocalDate startsOn,
                                       LocalDate endsOn) {
        return createRule(
                tutorId,
                studentId,
                RecurrenceType.WEEKLY,
                1,
                List.of(dayOfWeek),
                localTime,
                timezone,
                durationMinutes,
                startsOn,
                endsOn);
    }

    @Transactional
    public CreateRuleResult createRule(long tutorId,
                                       long studentId,
                                       RecurrenceType recurrenceType,
                                       Integer intervalValue,
                                       Collection<Short> daysOfWeek,
                                       LocalTime localTime,
                                       String timezone,
                                       int durationMinutes,
                                       LocalDate startsOn,
                                       LocalDate endsOn) {
        return createRule(
                tutorId, studentId, recurrenceType, intervalValue, daysOfWeek,
                localTime, timezone, durationMinutes, startsOn, endsOn, null);
    }

    @Transactional
    public CreateRuleResult createRule(long tutorId,
                                       long studentId,
                                       RecurrenceType recurrenceType,
                                       Integer intervalValue,
                                       Collection<Short> daysOfWeek,
                                       LocalTime localTime,
                                       String timezone,
                                       int durationMinutes,
                                       LocalDate startsOn,
                                       LocalDate endsOn,
                                       Long courseId) {
        var tutor = tutorLock.lock(tutorId);
        var student = studentService.requireOwned(tutorId, studentId);
        var created = createRuleInternal(
                tutor.getId(),
                tutor.getBufferMinutes(),
                student,
                recurrenceType,
                intervalValue,
                daysOfWeek,
                localTime,
                timezone,
                durationMinutes,
                startsOn,
                endsOn,
                courseId);
        if (courseId != null && !created.generatedLessons().isEmpty()) {
            var sortedIds = created.generatedLessons().stream()
                    .sorted(Comparator.comparing(Lesson::getStartAt).thenComparing(Lesson::getId))
                    .map(Lesson::getId)
                    .toList();
            courseService.autoAssignCourseLessons(tutorId, studentId, courseId, sortedIds);
        }
        return new CreateRuleResult(created.view(), created.generatedLessons().size());
    }

    @Transactional
    public CreateBatchResult createRulesBatch(long tutorId, List<RuleSpec> specs) {
        if (specs == null || specs.isEmpty()) {
            throw new IllegalArgumentException("Передайте хотя бы один слот расписания");
        }
        var tutor = tutorLock.lock(tutorId);
        var createdViews = new ArrayList<RecurringRuleView>(specs.size());
        var generatedByCourse = new LinkedHashMap<StudentCourseKey, List<Lesson>>();
        int totalGenerated = 0;
        for (var spec : specs) {
            var student = studentService.requireOwned(tutorId, spec.studentId());
            var result = createRuleInternal(
                    tutor.getId(),
                    tutor.getBufferMinutes(),
                    student,
                    spec.recurrenceType(),
                    spec.intervalValue(),
                    spec.daysOfWeek(),
                    spec.localTime(),
                    spec.timezone(),
                    spec.durationMinutes(),
                    spec.startsOn(),
                    spec.endsOn(),
                    spec.courseId());
            createdViews.add(result.view());
            totalGenerated += result.generatedLessons().size();
            if (spec.courseId() != null && !result.generatedLessons().isEmpty()) {
                generatedByCourse
                        .computeIfAbsent(new StudentCourseKey(spec.studentId(), spec.courseId()),
                                ignored -> new ArrayList<>())
                        .addAll(result.generatedLessons());
            }
        }
        for (var entry : generatedByCourse.entrySet()) {
            var sortedIds = entry.getValue().stream()
                    .sorted(Comparator.comparing(Lesson::getStartAt).thenComparing(Lesson::getId))
                    .map(Lesson::getId)
                    .toList();
            courseService.autoAssignCourseLessons(tutorId, entry.getKey().studentId(), entry.getKey().courseId(), sortedIds);
        }
        return new CreateBatchResult(createdViews, totalGenerated);
    }

    private InternalCreateResult createRuleInternal(long tutorId,
                                                    int bufferMinutes,
                                                    StudentSummary student,
                                                    RecurrenceType recurrenceType,
                                                    Integer intervalValue,
                                                    Collection<Short> daysOfWeek,
                                                    LocalTime localTime,
                                                    String timezone,
                                                    int durationMinutes,
                                                    LocalDate startsOn,
                                                    LocalDate endsOn,
                                                    Long courseId) {
        var effectiveType = recurrenceType != null ? recurrenceType : RecurrenceType.WEEKLY;
        int effectiveInterval = intervalValue != null ? intervalValue : 1;
        List<Short> normalizedDays = normalizeDays(effectiveType, daysOfWeek, startsOn);
        validateParameters(effectiveType, effectiveInterval, normalizedDays, localTime, durationMinutes, startsOn, endsOn);

        var effectiveTimezone = (timezone == null || timezone.isBlank()) ? defaultZone.getId() : timezone.trim();
        parseZone(effectiveTimezone);

        String courseTitle = null;
        if (courseId != null) {
            courseService.requireOwnedCourseForStudent(tutorId, student.id(), courseId);
            courseTitle = courseService.resolveCourseTitles(List.of(courseId)).get(courseId);
        }

        short primaryDay = effectiveType == RecurrenceType.WEEKLY
                ? normalizedDays.get(0)
                : (short) startsOn.getDayOfWeek().getValue();
        var rule = new RecurringRule(student.id(), primaryDay, localTime, durationMinutes, startsOn);
        rule.setRecurrenceType(effectiveType);
        rule.setIntervalValue(effectiveInterval);
        if (effectiveType == RecurrenceType.WEEKLY) {
            rule.setWeeklyDays(normalizedDays);
        }
        rule.setCourseId(courseId);
        rule.setTimezone(effectiveTimezone);
        rule.setEndsOn(endsOn);
        var saved = rules.saveAndFlush(rule);

        var generated = generateInstances(tutorId, bufferMinutes, saved, true);
        return new InternalCreateResult(toView(saved, student.displayName(), courseTitle), generated);
    }

    @Transactional
    public void deleteRule(long tutorId, long ruleId, boolean cancelFuture) {
        tutorLock.lock(tutorId);
        var rule = rules.findById(ruleId)
                .orElseThrow(() -> new ResourceNotFoundException("Регулярное правило не найдено: " + ruleId));
        studentService.requireOwned(tutorId, rule.getStudentId());

        if (cancelFuture) {
            var futureLessons = lessons.findByTutorIdAndRecurringRuleIdAndStatusInAndStartAtAfterOrderByStartAtAsc(
                    tutorId, ruleId, ACTIVE_STATUSES, Instant.now());
            for (var lesson : futureLessons) {
                lessonCancellation.cancelAndReassign(tutorId, lesson.getId());
            }
            courseService.syncStudentCourses(tutorId, rule.getStudentId());
        }
        rules.delete(rule);
    }

    @Transactional
    public int extendRule(long tutorId, long ruleId) {
        var tutor = tutorLock.lock(tutorId);
        var rule = rules.findById(ruleId)
                .orElseThrow(() -> new ResourceNotFoundException("Регулярное правило не найдено: " + ruleId));
        studentService.requireOwned(tutorId, rule.getStudentId());
        var generated = generateInstances(tutorId, tutor.getBufferMinutes(), rule, false);
        if (rule.getCourseId() != null && !generated.isEmpty()) {
            var sortedIds = generated.stream()
                    .sorted(Comparator.comparing(Lesson::getStartAt).thenComparing(Lesson::getId))
                    .map(Lesson::getId)
                    .toList();
            courseService.autoAssignCourseLessons(tutorId, rule.getStudentId(), rule.getCourseId(), sortedIds);
        }
        return generated.size();
    }

    private List<Lesson> generateInstances(long tutorId, int bufferMinutes, RecurringRule rule, boolean strictConflict) {
        var zone = parseZone(rule.getTimezone());
        var now = Instant.now();
        var today = LocalDate.now(zone);
        var horizonEnd = today.plusDays(horizonDays);

        var effectiveStart = rule.getStartsOn().isAfter(today) ? rule.getStartsOn() : today;
        var effectiveEnd = (rule.getEndsOn() != null && rule.getEndsOn().isBefore(horizonEnd))
                ? rule.getEndsOn()
                : horizonEnd;

        if (effectiveStart.isAfter(effectiveEnd)) {
            return List.of();
        }

        int interval = Math.max(1, rule.getIntervalValue());
        RecurrenceType type = rule.getRecurrenceType() != null ? rule.getRecurrenceType() : RecurrenceType.WEEKLY;
        var created = new ArrayList<Lesson>();

        switch (type) {
            case WEEKLY -> {
                var selectedDays = rule.getEffectiveDaysOfWeek();
                var anchorMonday = rule.getStartsOn().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                var startMonday = effectiveStart.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
                long weeksDiff = Math.max(0, ChronoUnit.WEEKS.between(anchorMonday, startMonday));
                long startCycle = (weeksDiff / interval) * interval;
                var weekMonday = anchorMonday.plusWeeks(startCycle);

                while (!weekMonday.isAfter(effectiveEnd)) {
                    for (short dayNum : selectedDays) {
                        var candidateDate = weekMonday.plusDays(dayNum - 1);
                        if (!candidateDate.isBefore(effectiveStart) && !candidateDate.isAfter(effectiveEnd)) {
                            tryCreateInstance(tutorId, bufferMinutes, rule, zone, now, candidateDate, strictConflict)
                                    .ifPresent(created::add);
                        }
                    }
                    weekMonday = weekMonday.plusWeeks(interval);
                }
            }
            case INTERVAL_DAYS -> {
                long daysDiff = Math.max(0, ChronoUnit.DAYS.between(rule.getStartsOn(), effectiveStart));
                long k = daysDiff == 0 ? 0 : (daysDiff + interval - 1) / interval;
                var cursor = rule.getStartsOn().plusDays(k * interval);
                while (!cursor.isAfter(effectiveEnd)) {
                    tryCreateInstance(tutorId, bufferMinutes, rule, zone, now, cursor, strictConflict)
                            .ifPresent(created::add);
                    cursor = cursor.plusDays(interval);
                }
            }
            case MONTHLY -> {
                long monthsDiff = Math.max(0, ChronoUnit.MONTHS.between(
                        rule.getStartsOn().withDayOfMonth(1),
                        effectiveStart.withDayOfMonth(1)));
                long step = (monthsDiff / interval) * interval;
                while (true) {
                    var cursor = rule.getStartsOn().plusMonths(step);
                    if (cursor.isAfter(effectiveEnd)) {
                        break;
                    }
                    if (!cursor.isBefore(effectiveStart)) {
                        tryCreateInstance(tutorId, bufferMinutes, rule, zone, now, cursor, strictConflict)
                                .ifPresent(created::add);
                    }
                    step += interval;
                }
            }
        }
        return created;
    }

    private Optional<Lesson> tryCreateInstance(long tutorId,
                                               int bufferMinutes,
                                               RecurringRule rule,
                                               ZoneId zone,
                                               Instant now,
                                               LocalDate cursor,
                                               boolean strictConflict) {
        var startAt = cursor.atTime(rule.getLocalTime()).atZone(zone).toInstant();
        var endAt = startAt.plus(Duration.ofMinutes(rule.getDurationMinutes()));

        if (!endAt.isAfter(now) || lessons.existsByRecurringRuleIdAndSourceInstanceDate(rule.getId(), cursor)) {
            return Optional.empty();
        }
        try {
            scheduleService.ensureSlotAvailable(tutorId, bufferMinutes, startAt, endAt, null);
            var lesson = new Lesson(tutorId, rule.getStudentId(), startAt, endAt);
            lesson.setRecurringSource(rule.getId(), cursor);
            return Optional.of(lessons.saveAndFlush(lesson));
        } catch (ConflictException conflict) {
            if (strictConflict) {
                throw new ConflictException(
                        "SLOT_CONFLICT",
                        "Конфликт расписания на " + cursor + " в " + rule.getLocalTime()
                                + ": " + conflict.getMessage());
            }
            return Optional.empty();
        }
    }

    private static List<Short> normalizeDays(RecurrenceType type, Collection<Short> daysOfWeek, LocalDate startsOn) {
        if (type != RecurrenceType.WEEKLY) {
            return startsOn == null ? List.of((short) 1) : List.of((short) startsOn.getDayOfWeek().getValue());
        }
        if (daysOfWeek == null || daysOfWeek.isEmpty()) {
            return List.of();
        }
        return daysOfWeek.stream()
                .filter(d -> d != null)
                .distinct()
                .sorted()
                .toList();
    }

    private static void validateParameters(RecurrenceType type,
                                           int intervalValue,
                                           List<Short> daysOfWeek,
                                           LocalTime localTime,
                                           int durationMinutes,
                                           LocalDate startsOn,
                                           LocalDate endsOn) {
        if (intervalValue < 1 || intervalValue > 365) {
            throw new IllegalArgumentException("Интервал повторения должен быть от 1 до 365");
        }
        if (type == RecurrenceType.WEEKLY) {
            if (daysOfWeek.isEmpty()) {
                throw new IllegalArgumentException("Выберите хотя бы один день недели");
            }
            for (short day : daysOfWeek) {
                if (day < 1 || day > 7) {
                    throw new IllegalArgumentException("День недели должен быть от 1 (пн) до 7 (вс)");
                }
            }
        }
        if (localTime == null) {
            throw new IllegalArgumentException("Укажите время начала");
        }
        if (durationMinutes <= 0 || durationMinutes > 360) {
            throw new IllegalArgumentException("Длительность должна быть от 1 до 360 минут");
        }
        if (startsOn == null) {
            throw new IllegalArgumentException("Укажите дату начала правила");
        }
        if (endsOn != null && endsOn.isBefore(startsOn)) {
            throw new IllegalArgumentException("Дата окончания не может быть раньше даты начала");
        }
    }

    private static ZoneId parseZone(String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (DateTimeException ex) {
            throw new IllegalArgumentException("Неизвестный часовой пояс: " + timezone);
        }
    }

    private static RecurringRuleView toView(RecurringRule rule, String studentName, String courseTitle) {
        var effectiveDays = rule.getEffectiveDaysOfWeek();
        return new RecurringRuleView(
                rule.getId(),
                rule.getStudentId(),
                studentName,
                rule.getCourseId(),
                courseTitle,
                rule.getRecurrenceType(),
                rule.getIntervalValue(),
                effectiveDays,
                effectiveDays.get(0),
                rule.getLocalTime(),
                rule.getTimezone(),
                rule.getDurationMinutes(),
                rule.getStartsOn(),
                rule.getEndsOn());
    }

    public record CreateRuleResult(RecurringRuleView rule, int generatedCount) {
    }

    public record CreateBatchResult(List<RecurringRuleView> rules, int generatedCount) {
    }

    private record InternalCreateResult(RecurringRuleView view, List<Lesson> generatedLessons) {
    }

    private record StudentCourseKey(long studentId, long courseId) {
    }

    public record RuleSpec(
            long studentId,
            RecurrenceType recurrenceType,
            Integer intervalValue,
            Collection<Short> daysOfWeek,
            LocalTime localTime,
            String timezone,
            int durationMinutes,
            LocalDate startsOn,
            LocalDate endsOn,
            Long courseId) {
        public RuleSpec(
                long studentId,
                RecurrenceType recurrenceType,
                Integer intervalValue,
                Collection<Short> daysOfWeek,
                LocalTime localTime,
                String timezone,
                int durationMinutes,
                LocalDate startsOn,
                LocalDate endsOn) {
            this(studentId, recurrenceType, intervalValue, daysOfWeek,
                    localTime, timezone, durationMinutes, startsOn, endsOn, null);
        }
    }
}
