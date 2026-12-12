-- =====================================================================
-- V4: отдельный SQLSTATE для конфликта слотов
--
-- Раньше backend отличал конфликт пересечения от прочих ошибок БД по
-- подстроке в тексте исключения. Это ломалось при любой правке сообщения
-- в V2. Теперь триггер поднимает собственный ERRCODE, а обработчик
-- смотрит на SQLSTATE, а не на текст.
--
-- Тело функции повторяет V2 без изменений, меняется только ERRCODE.
-- V2 не редактируется: он уже применён на существующих базах.
-- =====================================================================

CREATE OR REPLACE FUNCTION check_lesson_overlap()
RETURNS trigger AS $$
DECLARE
    v_buffer interval;
BEGIN
    IF NEW.status NOT IN ('SCHEDULED', 'RESCHEDULED') THEN
        RETURN NEW;
    END IF;

        SELECT make_interval(mins => buffer_minutes) INTO v_buffer
      FROM user_accounts
     WHERE id = NEW.tutor_id;

        IF EXISTS (
                SELECT 1
                    FROM lessons l
                 WHERE l.tutor_id = NEW.tutor_id
                     AND l.id IS DISTINCT FROM NEW.id
                     AND l.status IN ('SCHEDULED', 'RESCHEDULED')
                     AND l.start_at < NEW.end_at + v_buffer
                     AND l.end_at > NEW.start_at - v_buffer
        ) THEN
        RAISE EXCEPTION 'Занятие пересекается с другим занятием преподавателя (с учётом буфера)'
            USING ERRCODE = 'PZ001';
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
