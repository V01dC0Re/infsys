-- =====================================================================
-- V9: Привязка курса ученика к регулярному правилу расписания
-- =====================================================================

ALTER TABLE recurring_rules
    ADD COLUMN course_id bigint REFERENCES student_courses (id) ON DELETE SET NULL;
