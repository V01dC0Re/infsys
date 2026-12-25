package com.infsys.students.api;

import com.infsys.identity.application.TutorContext;
import com.infsys.students.application.StudentService;
import com.infsys.students.application.StudentSummary;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/students")
public class StudentController {
    private final StudentService studentService;
    private final TutorContext tutorContext;

    public StudentController(StudentService studentService, TutorContext tutorContext) {
        this.studentService = studentService;
        this.tutorContext = tutorContext;
    }

    @GetMapping
    public StudentsResponse list() {
        var tutorId = tutorContext.tutorId();
        var items = studentService.listForTutor(tutorId).stream()
                .map(StudentController::toDto)
                .toList();
        return new StudentsResponse(items);
    }

    @GetMapping("/{id}")
    public StudentDto get(@PathVariable long id) {
        return toDto(studentService.requireOwned(tutorContext.tutorId(), id));
    }

    @PostMapping
    public ResponseEntity<StudentDto> create(@Valid @RequestBody SaveStudentRequest request) {
        var created = studentService.createStudent(
                tutorContext.tutorId(),
                request.firstName(),
                request.lastName(),
                request.notes());
        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(created));
    }

    @PutMapping("/{id}")
    public StudentDto update(@PathVariable long id,
                             @Valid @RequestBody SaveStudentRequest request) {
        var updated = studentService.updateStudent(
                tutorContext.tutorId(),
                id,
                request.firstName(),
                request.lastName(),
                request.notes());
        return toDto(updated);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        studentService.deleteStudent(tutorContext.tutorId(), id);
    }

    @PostMapping("/{id}/share-link")
    public StudentDto generateShareLink(@PathVariable long id) {
        return toDto(studentService.generateShareToken(tutorContext.tutorId(), id));
    }

    @DeleteMapping("/{id}/share-link")
    public StudentDto revokeShareLink(@PathVariable long id) {
        return toDto(studentService.revokeShareToken(tutorContext.tutorId(), id));
    }

    private static StudentDto toDto(StudentSummary summary) {
        return new StudentDto(
                summary.id(),
                summary.firstName(),
                summary.lastName(),
                summary.displayName(),
                summary.notes(),
                summary.shareToken());
    }

    public record StudentsResponse(List<StudentDto> students) {
    }

    public record StudentDto(
            long id,
            String firstName,
            String lastName,
            String displayName,
            String notes,
            String shareToken) {
    }

    public record SaveStudentRequest(
            @NotBlank(message = "Укажите имя ученика")
            @Size(max = 120, message = "Имя не длиннее 120 символов")
            String firstName,
            @Size(max = 120, message = "Фамилия не длиннее 120 символов")
            String lastName,
            @Size(max = 2000, message = "Заметки не длиннее 2000 символов")
            String notes) {
    }
}
