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
            @RequestParam(defaultValue = "60") int durationMinutes) {
        if (durationMinutes <= 0) {
            throw new IllegalArgumentException("Длительность занятия должна быть положительной");
        }
        var tutorId = tutorContext.tutorId();
        var result = service.find(tutorId, from.toInstant(), to.toInstant(),
                Duration.ofMinutes(durationMinutes));
        return new SlotsResponse(tutorId, service.zone().getId(), durationMinutes, result.bufferMinutes(),
                result.workStart().toString(), result.workEnd().toString(),
                result.free().stream().map(slot -> new SlotDto(slot.startAt(), slot.endAt(), slot.minutes())).toList(),
                result.busy().stream()
                        .map(slot -> new BusyDto(slot.startAt(), slot.endAt(), slot.studentName()))
                        .toList());
    }

    public record SlotsResponse(long tutorId, String timeZone, int durationMinutes, int bufferMinutes,
                                String workStart, String workEnd, List<SlotDto> slots, List<BusyDto> busy) {
    }

    public record SlotDto(Instant startAt, Instant endAt, long minutes) {
    }

    public record BusyDto(Instant startAt, Instant endAt, String studentName) {
    }
}