package com.infsys.students.application;

import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.students.persistence.StudentProfile;
import com.infsys.students.persistence.StudentProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StudentServiceTest {
    private static final long TUTOR_ID = 1L;

    @Mock private StudentProfileRepository students;
    @Mock private UserAccountRepository accounts;

    private StudentService service;

    @BeforeEach
    void setUp() {
        service = new StudentService(students, accounts);
    }

    @Test
    void createsAndUpdatesStudentWithValidBoardUrl() {
        when(accounts.existsById(TUTOR_ID)).thenReturn(true);
        when(students.saveAndFlush(any(StudentProfile.class))).thenAnswer(invocation -> {
            StudentProfile profile = invocation.getArgument(0);
            if (profile.getId() == null) {
                ReflectionTestUtils.setField(profile, "id", 10L);
            }
            return profile;
        });

        var created = service.createStudent(TUTOR_ID, "  Анна ", " Петрова ", "  ОГЭ  ", "https://miro.com/app/board/123");
        assertThat(created.id()).isEqualTo(10L);
        assertThat(created.displayName()).isEqualTo("Анна Петрова");
        assertThat(created.notes()).isEqualTo("ОГЭ");
        assertThat(created.boardUrl()).isEqualTo("https://miro.com/app/board/123");

        var existing = new StudentProfile(TUTOR_ID, "Анна");
        ReflectionTestUtils.setField(existing, "id", 10L);
        when(students.findByIdAndTutorId(10L, TUTOR_ID)).thenReturn(Optional.of(existing));

        var updated = service.updateStudent(TUTOR_ID, 10L, "Анна", null, null, null);
        assertThat(updated.displayName()).isEqualTo("Анна");
        assertThat(updated.boardUrl()).isNull();
    }

    @Test
    void rejectsUnsafeOrMalformedBoardUrlAndMissingStudent() {
        when(accounts.existsById(TUTOR_ID)).thenReturn(true);

        assertThatThrownBy(() -> service.createStudent(TUTOR_ID, "Анна", null, null, "javascript:alert(1)"))
                .isInstanceOf(IllegalArgumentException.class);

        when(students.findByIdAndTutorId(99L, TUTOR_ID)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.deleteStudent(TUTOR_ID, 99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void deletesOwnedStudent() {
        var existing = new StudentProfile(TUTOR_ID, "Марк");
        ReflectionTestUtils.setField(existing, "id", 11L);
        when(students.findByIdAndTutorId(11L, TUTOR_ID)).thenReturn(Optional.of(existing));

        service.deleteStudent(TUTOR_ID, 11L);
        verify(students).delete(existing);
    }
}
