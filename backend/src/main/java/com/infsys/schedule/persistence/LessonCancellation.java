package com.infsys.schedule.persistence;

import jakarta.persistence.EntityManager;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class LessonCancellation {
    private final EntityManager entityManager;
    private final JdbcTemplate jdbcTemplate;

    public LessonCancellation(EntityManager entityManager, JdbcTemplate jdbcTemplate) {
        this.entityManager = entityManager;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional
    public void cancelAndReassign(long tutorId, long lessonId) {
        entityManager.flush();
        jdbcTemplate.query("select cancel_lesson_and_reassign(?, ?)",
                resultSet -> { }, lessonId, tutorId);
        entityManager.clear();
    }
}