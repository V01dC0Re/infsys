-- =====================================================================
-- V7: убираем из урока шаблона и курса длительность, приоритет,
--     инфраструктуру бейджа «обновлено преподавателем» и ссылку
--     на внешнюю доску ученика.
--
-- Длительность занятия в расписании (lessons, recurring_rules) не трогается:
-- это другое поле другого процесса.
--
-- Зависимые CHECK-ограничения (template_topics_duration_minutes_check,
-- ck_student_lessons_override_duration, ck_student_lessons_snapshot_duration)
-- ссылаются только на удаляемые колонки и падают вместе с ними.
-- V1–V6 не переписываются.
-- =====================================================================

ALTER TABLE template_lessons
    DROP COLUMN duration_minutes,
    DROP COLUMN content_updated_at;

ALTER TABLE student_lessons
    DROP COLUMN priority,
    DROP COLUMN override_duration_minutes,
    DROP COLUMN snapshot_duration_minutes,
    DROP COLUMN last_viewed_at;

ALTER TABLE student_profiles
    DROP COLUMN board_url;
