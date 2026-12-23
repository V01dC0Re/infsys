package com.infsys.curriculum.api;

import com.infsys.common.api.ApiExceptionHandler;
import com.infsys.common.application.ConflictException;
import com.infsys.common.config.SecurityConfig;
import com.infsys.curriculum.application.CourseTemplateService;
import com.infsys.curriculum.application.CourseTemplateView;
import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.StudentCourseService;
import com.infsys.curriculum.application.StudentCourseView;
import com.infsys.identity.application.TutorContext;
import com.infsys.students.api.StudentController;
import com.infsys.students.application.StudentService;
import com.infsys.students.application.StudentSummary;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
        StudentController.class,
        CourseTemplateController.class,
        StudentCourseController.class
})
@Import({ApiExceptionHandler.class, SecurityConfig.class})
@WithMockUser
class CurriculumAndStudentWebTest {

    @Autowired private MockMvc mockMvc;
    @MockBean private StudentService studentService;
    @MockBean private CourseTemplateService templateService;
    @MockBean private StudentCourseService courseService;
    @MockBean private TutorContext tutorContext;

    @Test
    void studentCreateDeleteAndValidationWork() throws Exception {
        when(tutorContext.tutorId()).thenReturn(1L);
        when(studentService.createStudent(1L, "Анна", "Иванова", "ОГЭ"))
                .thenReturn(new StudentSummary(5L, "Анна", "Иванова", "ОГЭ"));

        mockMvc.perform(post("/api/v1/students")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"firstName": "Анна", "lastName": "Иванова", "notes": "ОГЭ"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.notes").value("ОГЭ"))
                .andExpect(jsonPath("$.boardUrl").doesNotExist());

        mockMvc.perform(post("/api/v1/students")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\": \"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(delete("/api/v1/students/5"))
                .andExpect(status().isNoContent());
    }

    @Test
    void templatesAndCourseContractsWork() throws Exception {
        when(tutorContext.tutorId()).thenReturn(1L);
        when(templateService.createTemplate(1L, "Алгебра", "Курс"))
                .thenReturn(new CourseTemplateView(3L, "Алгебра", "Курс", List.of(), List.of()));

        mockMvc.perform(post("/api/v1/templates")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Алгебра\", \"description\": \"Курс\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(3));

        when(templateService.archiveLesson(1L, 3L, 20L))
                .thenReturn(new CourseTemplateView(3L, "Алгебра", "Курс", List.of(), List.of(
                        new CourseTemplateView.TemplateLessonView(20L, 0, "Тема 1", null, true, List.of()))));

        mockMvc.perform(delete("/api/v1/templates/3/lessons/20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lessons[0].archived").value(true))
                .andExpect(jsonPath("$.lessons[0].durationMinutes").doesNotExist());

        when(courseService.createCourse(1L, 5L, 3L, null))
                .thenReturn(course(8L, "Алгебра", false));

        mockMvc.perform(post("/api/v1/students/5/courses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"templateId\": 3}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Алгебра"));

        // Итоговый контент приходит с признаками переопределения/прохождения
        when(courseService.updateLessonContent(eq(1L), eq(8L), eq(100L), eq("Своё"), eq("Описание")))
                .thenReturn(course(8L, "Алгебра", true));

        mockMvc.perform(put("/api/v1/courses/8/lessons/100")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Своё\", \"description\": \"Описание\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lessons[0].titleOverridden").value(true))
                .andExpect(jsonPath("$.lessons[0].title").value("Своё"));

        // Прохождение урока
        when(courseService.completeLesson(1L, 8L, 100L)).thenReturn(course(8L, "Алгебра", true));

        mockMvc.perform(post("/api/v1/courses/8/lessons/100/complete"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lessons[0].completed").value(true));

        // Полная замена состава уроков занятия
        when(courseService.assignClassTopics(eq(1L), eq(10L), eq(List.of(100L, 101L))))
                .thenReturn(List.of(
                        new LessonTopicSummary(100L, "Тема 1", 0, (short) 0, false),
                        new LessonTopicSummary(101L, "Тема 2", 1, (short) 1, false)));

        mockMvc.perform(put("/api/v1/lessons/10/topics")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lessonIds\": [100, 101]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.topics.length()").value(2));

        when(courseService.assignClassTopics(eq(1L), eq(10L), eq(List.of(100L, 200L))))
                .thenThrow(new ConflictException("COURSE_MISMATCH", "Разные курсы"));

        mockMvc.perform(put("/api/v1/lessons/10/topics")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lessonIds\": [100, 200]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COURSE_MISMATCH"));
    }

    /** Удалённые вместе с приоритетом и бейджем эндпоинты не должны ожить. */
    @Test
    void removedPriorityAndViewEndpointsAreGone() throws Exception {
        when(tutorContext.tutorId()).thenReturn(1L);

        mockMvc.perform(patch("/api/v1/courses/8/lessons/100/priority")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"priority\": \"HIGH\"}"))
                .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/v1/courses/8/lessons/100/view"))
                .andExpect(status().isNotFound());
    }

    @Test
    void reorderOfCompletedLessonIsReportedAsConflict() throws Exception {
        when(tutorContext.tutorId()).thenReturn(1L);
        when(courseService.reorderLessons(1L, 8L, List.of(100L)))
                .thenThrow(new ConflictException("LESSON_LOCKED",
                        "Пройденный урок нельзя переставить: его позиция в списке зафиксирована"));

        mockMvc.perform(put("/api/v1/courses/8/lessons/order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"lessonIds\": [100]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LESSON_LOCKED"));
    }

    private static StudentCourseView course(long id, String title, boolean overridden) {
        return new StudentCourseView(
                id, 5L, 3L, title, null, overridden, false, false, List.of(),
                List.of(new StudentCourseView.StudentLessonView(
                        100L, id, 20L, 0, overridden ? "Своё" : title, null,
                        overridden, false,
                        overridden, false, List.of(), List.of(), null, (short) 0, null)),
                List.of());
    }
}
