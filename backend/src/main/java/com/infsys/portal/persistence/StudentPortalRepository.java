package com.infsys.portal.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface StudentPortalRepository extends JpaRepository<StudentPortal, Long> {
    Optional<StudentPortal> findByToken(String token);
}
