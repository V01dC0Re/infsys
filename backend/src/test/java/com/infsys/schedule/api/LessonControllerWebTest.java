package com.infsys.schedule.api;

import com.infsys.common.api.ApiExceptionHandler;
import com.infsys.common.application.ConflictException;
import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.common.config.SecurityConfig;
import com.infsys.identity.application.TutorContext;
import com.infsys.schedule.application.LessonApplicationService;
import com.infsys.schedule.application.LessonView;
import com.infsys.schedule.domain.LessonStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = LessonController.class)
@Import({ApiExceptionHandler.class, SecurityConfig.class})
@WithMockUser
class LessonControllerWebTest {

    @Autowired private MockMvc mockMvc;
    @MockBean private LessonApplicationService service;
    @MockBean private TutorContext tutorContext;

    @Test
    void listReturnsCalendarLessons() throws Exception {
        when(tutorContext.tutorId()).thenReturn(1L);
        var start = Instant.parse("2035-03-05T07:00:00Z");
        var end = Instant.parse("2035-03-05T08:00:00Z");
        when(service.getCalendar(eq(1L), any(), any(), eq(false)))
                .thenReturn(new LessonApplicationService.CalendarView(1L, "Europe/Moscow", 5,
                        List.of(new LessonView(10L, 2L, "Анна", start, end,
                                LessonStatus.SCHEDULED, 0, null, null, List.of()))));

        mockMvc.perform(get("/api/v1/lessons")
                        .param("from", "2035-03-05T00:00:00+03:00")
                        .param("to", "2035-03-12T00:00:00+03:00"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bufferMinutes").value(5))
                .andExpect(jsonPath("$.lessons[0].id").value(10))
                .andExpect(jsonPath("$.lessons[0].studentName").value("Анна"))
                .andExpect(jsonPath("$.lessons[0].status").value("SCHEDULED"));
    }

    @Test
    void createReturns201AndMapsValidationAndConflictErrors() throws Exception {
        when(tutorContext.tutorId()).thenReturn(1L);
        var start = Instant.parse("2035-03-05T07:00:00Z");
        var end = Instant.parse("2035-03-05T08:00:00Z");
        when(service.createLesson(1L, 2L, start, end))
                .thenReturn(new LessonView(15L, 2L, "Анна", start, end,
                        LessonStatus.SCHEDULED, 0, null, null, List.of()));

        mockMvc.perform(post("/api/v1/lessons")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"studentId": 2, "startAt": "2035-03-05T10:00:00+03:00", "endAt": "2035-03-05T11:00:00+03:00"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(15));

        mockMvc.perform(post("/api/v1/lessons")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.fieldErrors.studentId").exists());

        when(service.createLesson(1L, 2L, start, end))
                .thenThrow(new ConflictException("SLOT_CONFLICT", "Пересечение"));

        mockMvc.perform(post("/api/v1/lessons")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"studentId": 2, "startAt": "2035-03-05T10:00:00+03:00", "endAt": "2035-03-05T11:00:00+03:00"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SLOT_CONFLICT"));
    }

    @Test
    void cancelAndRescheduleReturn404And409Properly() throws Exception {
        when(tutorContext.tutorId()).thenReturn(1L);
        when(service.cancelLesson(1L, 99L, 0))
                .thenThrow(new ResourceNotFoundException("Занятие не найдено: 99"));

        mockMvc.perform(post("/api/v1/lessons/99/cancel")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\": 0}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        when(service.rescheduleLesson(eq(1L), eq(10L), eq(0), any(), any()))
                .thenThrow(new ConflictException("VERSION_CONFLICT", "Версия устарела"));

        mockMvc.perform(post("/api/v1/lessons/10/reschedule")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"version": 0, "startAt": "2035-03-06T10:00:00+03:00", "endAt": "2035-03-06T11:00:00+03:00"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    }
}
