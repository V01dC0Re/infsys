package com.infsys.students.application;

import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.identity.application.TokenHashing;
import com.infsys.identity.persistence.UserAccountRepository;
import com.infsys.students.persistence.StudentProfile;
import com.infsys.students.persistence.StudentProfileRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class StudentService {
    private final StudentProfileRepository students;
    private final UserAccountRepository accounts;

    public StudentService(StudentProfileRepository students, UserAccountRepository accounts) {
        this.students = students;
        this.accounts = accounts;
    }

    @Transactional(readOnly = true)
    public List<StudentSummary> listForTutor(long tutorId) {
        return students.findByTutorIdOrderByFirstNameAscIdAsc(tutorId).stream()
                .map(StudentService::toSummary)
                .toList();
    }

    @Transactional(readOnly = true)
    public StudentSummary requireOwned(long tutorId, long studentId) {
        var student = students.findByIdAndTutorId(studentId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Ученик не найден: " + studentId));
        return toSummary(student);
    }

    @Transactional(readOnly = true)
    public Map<Long, StudentSummary> findMapByIds(long tutorId, Collection<Long> studentIds) {
        if (studentIds.isEmpty()) {
            return Map.of();
        }
        return students.findByTutorIdAndIdIn(tutorId, studentIds).stream()
                .collect(Collectors.toMap(StudentProfile::getId, StudentService::toSummary));
    }

    @Transactional(readOnly = true)
    public Optional<Long> findTutorIdByStudentId(long studentId) {
        return students.findById(studentId).map(StudentProfile::getTutorId);
    }

    @Transactional
    public StudentSummary createStudent(long tutorId,
                                        String firstName,
                                        String lastName,
                                        String notes) {
        if (!accounts.existsById(tutorId)) {
            throw new ResourceNotFoundException("Преподаватель не найден: " + tutorId);
        }
        var profile = new StudentProfile(tutorId, normalizeRequired(firstName, "Укажите имя ученика"));
        profile.setLastName(normalizeOptional(lastName));
        profile.setNotes(normalizeOptional(notes));
        return toSummary(students.saveAndFlush(profile));
    }

    @Transactional
    public StudentSummary updateStudent(long tutorId,
                                        long studentId,
                                        String firstName,
                                        String lastName,
                                        String notes) {
        var profile = students.findByIdAndTutorId(studentId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Ученик не найден: " + studentId));
        profile.setFirstName(normalizeRequired(firstName, "Укажите имя ученика"));
        profile.setLastName(normalizeOptional(lastName));
        profile.setNotes(normalizeOptional(notes));
        return toSummary(students.saveAndFlush(profile));
    }

    @Transactional
    public void deleteStudent(long tutorId, long studentId) {
        var profile = students.findByIdAndTutorId(studentId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Ученик не найден: " + studentId));
        students.delete(profile);
    }

    @Transactional
    public StudentSummary generateShareToken(long tutorId, long studentId) {
        var profile = students.findByIdAndTutorId(studentId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Ученик не найден: " + studentId));
        profile.setShareToken(TokenHashing.generateToken(18));
        return toSummary(students.saveAndFlush(profile));
    }

    @Transactional
    public StudentSummary revokeShareToken(long tutorId, long studentId) {
        var profile = students.findByIdAndTutorId(studentId, tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Ученик не найден: " + studentId));
        profile.setShareToken(null);
        return toSummary(students.saveAndFlush(profile));
    }

    private static String normalizeRequired(String value, String errorMessage) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(errorMessage);
        }
        return value.trim();
    }

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static StudentSummary toSummary(StudentProfile profile) {
        return new StudentSummary(
                profile.getId(),
                profile.getFirstName(),
                profile.getLastName(),
                profile.getNotes(),
                profile.getShareToken());
    }
}
