package com.infsys.schedule.api;

import com.infsys.identity.application.TutorContext;
import com.infsys.schedule.application.SlotFinderService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

@RestController
@RequestMapping("/api/v1/schedule")
public class SlotController {
    private final SlotFinderService service;
    private final TutorContext tutorContext;

    public SlotController(SlotFinderService service, TutorContext tutorContext) {
        this.service = service;
        this.tutorContext = tutorContext;
    }

    @GetMapping("/slots")
    public SlotsResponse slots(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
            @RequestParam(defaultValue = "60") int durationMinutes,
            @RequestParam(required = false) Long excludeLessonId,
            @RequestParam(required = false) Integer bufferMinutes) {
        if (durationMinutes <= 0) {
            throw new IllegalArgumentException("Длительность занятия должна быть положительной");
        }
        var tutorId = tutorContext.tutorId();
        var result = service.search(tutorId, from.toInstant(), to.toInstant(),
                Duration.ofMinutes(durationMinutes), excludeLessonId, bufferMinutes);
        return new SlotsResponse(
                tutorId,
                result.timeZone(),
                result.bufferMinutes(),
                durationMinutes,
                result.workStart().toString(),
                result.workEnd().toString(),
                result.slots().stream().map(slot -> new SlotDto(slot.startAt(), slot.endAt(), slot.minutes())).toList());
    }

    public record SlotsResponse(long tutorId, String timeZone, int bufferMinutes,
                                int durationMinutes, String workStart, String workEnd, List<SlotDto> slots) {
    }

    public record SlotDto(Instant startAt, Instant endAt, long minutes) {
    }
}
