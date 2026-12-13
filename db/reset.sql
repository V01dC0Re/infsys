-- =====================================================================
-- Очистка данных приложения.
--
-- Удаляет ВСЕ строки во всех таблицах, кроме flyway_schema_history:
-- схема и версия миграций остаются как есть. Идентификаторы сбрасываются,
-- поэтому после очистки новые записи начинаются с 1.
--
-- Использование:
--   ./run.sh reset
--   (или) docker exec -i infsys-postgres psql -U infsys -d infsys < db/reset.sql
-- =====================================================================

TRUNCATE TABLE
    user_accounts,
    student_profiles,
    recurring_rules,
    lessons,
    course_templates,
    template_lessons,
    student_courses,
    student_lessons,
    hidden_template_lessons,
    materials,
    lesson_materials,
    student_lesson_materials,
    board_scenes,
    refresh_sessions
    RESTART IDENTITY CASCADE;
