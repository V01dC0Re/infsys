-- =====================================================================
-- V3: дополнительные поля из SRS (ссылка на внешнюю доску ученика,
--     описание шаблона курса и название индивидуального учебного плана)
-- =====================================================================

ALTER TABLE student_profiles
    ADD COLUMN board_url text;

ALTER TABLE course_templates
    ADD COLUMN description text;

ALTER TABLE study_plans
    ADD COLUMN title text NOT NULL DEFAULT 'Учебный план';
