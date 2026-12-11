package com.infsys.curriculum.api;

import com.infsys.common.api.ApiExceptionHandler;
import com.infsys.common.application.ConflictException;
import com.infsys.common.config.SecurityConfig;
import com.infsys.curriculum.application.CourseTemplateService;
import com.infsys.curriculum.application.CourseTemplateView;
import com.infsys.curriculum.application.LessonTopicSummary;
import com.infsys.curriculum.application.StudyPlanService;
import com.infsys.curriculum.application.StudyPlanView;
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
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {
        StudentController.class,
        CourseTemplateController.class,
        StudyPlanController.class
})
@Import({ApiExceptionHandler.class, SecurityConfig.class})
class CurriculumAndStudentWebTest {

    @Autowired private MockMvc mockMvc;
    @MockBean private StudentService studentService;
    @MockBean private CourseTemplateService templateService;
    @MockBean private StudyPlanService studyPlanService;
    @MockBean private TutorContext tutorContext;

    @Test
    void studentCreateDeleteAndValidationWork() throws Exception {
        when(tutorContext.tutorId()).thenReturn(1L);
        when(studentService.createStudent(1L, "Анна", "Иванова", "ОГЭ", "https://miro.com/b/1"))
                .thenReturn(new StudentSummary(5L, "Анна", "Иванова", "ОГЭ", "https://miro.com/b/1"));

        mockMvc.perform(post("/api/v1/students")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"firstName": "Анна", "lastName": "Иванова", "notes": "ОГЭ", "boardUrl": "https://miro.com/b/1"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.boardUrl").value("https://miro.com/b/1"));

        mockMvc.perform(post("/api/v1/students")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"firstName\": \"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(delete("/api/v1/students/5"))
                .andExpect(status().isNoContent());
    }

    @Test
    void templatesAndLessonTopicAssignmentContractsWork() throws Exception {
        when(tutorContext.tutorId()).thenReturn(1L);
        when(templateService.createTemplate(1L, "Алгебра", "Курс"))
                .thenReturn(new CourseTemplateView(3L, "Алгебра", "Курс", List.of()));

        mockMvc.perform(post("/api/v1/templates")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\": \"Алгебра\", \"description\": \"Курс\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(3));

        when(studyPlanService.createPlan(1L, 5L, 3L, null))
                .thenReturn(new StudyPlanView(8L, 5L, 3L, "Алгебра", List.of()));

        mockMvc.perform(post("/api/v1/students/5/plans")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"templateId\": 3}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.title").value("Алгебра"));

        when(studyPlanService.assignLessonTopics(eq(1L), eq(10L), eq(List.of(100L, 101L))))
                .thenReturn(List.of(
                        new LessonTopicSummary(100L, "Тема 1", 0, (short) 0, false),
                        new LessonTopicSummary(101L, "Тема 2", 1, (short) 1, false)));

        mockMvc.perform(put("/api/v1/lessons/10/topics")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemIds\": [100, 101]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.topics.length()").value(2));

        when(studyPlanService.assignLessonTopics(eq(1L), eq(10L), eq(List.of(100L, 200L))))
                .thenThrow(new ConflictException("PLAN_MISMATCH", "Разные планы"));

        mockMvc.perform(put("/api/v1/lessons/10/topics")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemIds\": [100, 200]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PLAN_MISMATCH"));
    }
}
