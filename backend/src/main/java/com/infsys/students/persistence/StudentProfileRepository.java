package com.infsys.students.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StudentProfileRepository extends JpaRepository<StudentProfile, Long> {
    Optional<StudentProfile> findByIdAndTutorId(long id, long tutorId);
    Optional<StudentProfile> findByShareToken(String shareToken);
    List<StudentProfile> findByTutorIdOrderByFirstNameAscIdAsc(long tutorId);
    List<StudentProfile> findByTutorIdAndIdIn(long tutorId, Collection<Long> ids);
}
