package com.infsys.schedule.api;

import com.infsys.identity.application.TutorContext;
import com.infsys.schedule.application.RecurringRuleService;
import com.infsys.schedule.application.RecurringRuleView;
import com.infsys.schedule.domain.RecurrenceType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/recurring-rules")
public class RecurringRuleController {
    private final RecurringRuleService service;
    private final TutorContext tutorContext;

    public RecurringRuleController(RecurringRuleService service, TutorContext tutorContext) {
        this.service = service;
        this.tutorContext = tutorContext;
    }

    @GetMapping
    public RulesResponse list(@RequestParam(required = false) Long studentId) {
        var items = service.listRules(tutorContext.tutorId(), studentId).stream()
                .map(RecurringRuleController::toDto)
                .toList();
        return new RulesResponse(items);
    }

    @PostMapping
    public ResponseEntity<CreateRuleResponse> create(@Valid @RequestBody CreateRecurringRuleRequest request) {
        List<Short> effectiveDays = request.daysOfWeek();
        if ((effectiveDays == null || effectiveDays.isEmpty()) && request.dayOfWeek() != null) {
            effectiveDays = List.of(request.dayOfWeek());
        }
        var result = service.createRule(
                tutorContext.tutorId(),
                request.studentId(),
                request.recurrenceType(),
                request.intervalValue(),
                effectiveDays,
                request.localTime(),
                request.timezone(),
                request.durationMinutes(),
                request.startsOn(),
                request.endsOn(),
                request.courseId());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new CreateRuleResponse(toDto(result.rule()), result.generatedCount()));
    }

    @PostMapping("/batch")
    public ResponseEntity<BatchCreateResponse> createBatch(@Valid @RequestBody BatchCreateRequest request) {
        var specs = request.rules().stream()
                .map(r -> {
                    List<Short> effectiveDays = r.daysOfWeek();
                    if ((effectiveDays == null || effectiveDays.isEmpty()) && r.dayOfWeek() != null) {
                        effectiveDays = List.of(r.dayOfWeek());
                    }
                    return new RecurringRuleService.RuleSpec(
                            r.studentId(),
                            r.recurrenceType(),
                            r.intervalValue(),
                            effectiveDays,
                            r.localTime(),
                            r.timezone(),
                            r.durationMinutes(),
                            r.startsOn(),
                            r.endsOn(),
                            r.courseId());
                })
                .toList();
        var result = service.createRulesBatch(tutorContext.tutorId(), specs);
        return ResponseEntity.status(HttpStatus.CREATED).body(new BatchCreateResponse(
                result.rules().stream().map(RecurringRuleController::toDto).toList(),
                result.generatedCount()));
    }

    @PostMapping("/{id}/extend")
    public ExtendResponse extend(@PathVariable long id) {
        int generated = service.extendRule(tutorContext.tutorId(), id);
        return new ExtendResponse(generated);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id,
                       @RequestParam(defaultValue = "false") boolean cancelFuture) {
        service.deleteRule(tutorContext.tutorId(), id, cancelFuture);
    }

    private static RecurringRuleDto toDto(RecurringRuleView view) {
        return new RecurringRuleDto(
                view.id(),
                view.studentId(),
                view.studentName(),
                view.courseId(),
                view.courseTitle(),
                view.recurrenceType(),
                view.intervalValue(),
                view.daysOfWeek(),
                view.dayOfWeek(),
                view.localTime(),
                view.timezone(),
                view.durationMinutes(),
                view.startsOn(),
                view.endsOn());
    }

    public record RulesResponse(List<RecurringRuleDto> rules) {
    }

    public record CreateRuleResponse(RecurringRuleDto rule, int generatedCount) {
    }

    public record BatchCreateResponse(List<RecurringRuleDto> rules, int generatedCount) {
    }

    public record BatchCreateRequest(
            @NotEmpty(message = "Добавьте хотя бы один слот расписания")
            @Valid
            List<CreateRecurringRuleRequest> rules) {
    }

    public record ExtendResponse(int generatedCount) {
    }

    public record RecurringRuleDto(
            long id,
            long studentId,
            String studentName,
            Long courseId,
            String courseTitle,
            RecurrenceType recurrenceType,
            int intervalValue,
            List<Short> daysOfWeek,
            short dayOfWeek,
            LocalTime localTime,
            String timezone,
            int durationMinutes,
            LocalDate startsOn,
            LocalDate endsOn) {
    }

    public record CreateRecurringRuleRequest(
            @NotNull(message = "Выберите ученика") Long studentId,
            Long courseId,
            RecurrenceType recurrenceType,
            @Min(value = 1, message = "Интервал должен быть от 1")
            @Max(value = 365, message = "Интервал не больше 365")
            Integer intervalValue,
            List<Short> daysOfWeek,
            @Min(value = 1, message = "День недели от 1 до 7")
            @Max(value = 7, message = "День недели от 1 до 7")
            Short dayOfWeek,
            @NotNull(message = "Укажите время занятия") LocalTime localTime,
            String timezone,
            @NotNull(message = "Укажите длительность")
            @Min(value = 5, message = "Длительность не меньше 5 минут")
            @Max(value = 360, message = "Длительность не больше 360 минут")
            Integer durationMinutes,
            @NotNull(message = "Укажите дату начала") LocalDate startsOn,
            LocalDate endsOn) {
    }
}
