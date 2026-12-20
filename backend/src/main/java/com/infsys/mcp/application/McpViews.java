package com.infsys.mcp.application;

import com.infsys.curriculum.application.CourseTemplateView;
import com.infsys.schedule.application.LessonView;
import com.infsys.students.application.StudentSummary;

import java.util.List;

/** Компактные ответы MCP-инструментов, которые не совпадают с REST-вьюхами. */
public final class McpViews {
    private McpViews() {
    }

    public record StudentView(long id, String displayName, String firstName, String lastName, String notes) {
        public static StudentView from(StudentSummary summary) {
            return new StudentView(
                    summary.id(),
                    summary.displayName(),
                    summary.firstName(),
                    summary.lastName(),
                    summary.notes());
        }
    }

    public record StudentsView(List<StudentView> students) {
    }

    public record TemplatesView(List<CourseTemplateView> templates) {
    }

    public record CalendarView(String timeZone, int bufferMinutes, List<LessonView> lessons) {
    }
}
