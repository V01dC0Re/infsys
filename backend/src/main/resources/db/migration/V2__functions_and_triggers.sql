-- =====================================================================
-- PL/pgSQL: критические операции и проверки целостности (V2)
-- =====================================================================

-- ---------------------------------------------------------------------
-- Проверка пересечения интервалов занятий с учётом буфера преподавателя.
-- Только активные занятия занимают время в сетке.
-- ---------------------------------------------------------------------
CREATE OR REPLACE FUNCTION check_lesson_overlap()
RETURNS trigger AS $$
DECLARE
    v_buffer   integer;
    v_conflict bigint;
BEGIN
    IF NEW.status NOT IN ('SCHEDULED', 'RESCHEDULED') THEN
        RETURN NEW;
    END IF;

    SELECT buffer_minutes INTO v_buffer
      FROM user_accounts
     WHERE id = NEW.tutor_id;

    v_buffer := COALESCE(v_buffer, 0);

    SELECT l.id INTO v_conflict
      FROM lessons l
     WHERE l.tutor_id = NEW.tutor_id
       AND l.id IS DISTINCT FROM NEW.id
       AND l.status IN ('SCHEDULED', 'RESCHEDULED')
       AND l.start_at < NEW.end_at   + make_interval(mins => v_buffer)
       AND l.end_at   > NEW.start_at - make_interval(mins => v_buffer)
     LIMIT 1;

    IF v_conflict IS NOT NULL THEN
        RAISE EXCEPTION 'Занятие пересекается с другим занятием преподавателя (с учётом буфера)';
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_lesson_overlap ON lessons;
CREATE TRIGGER trg_lesson_overlap
    BEFORE INSERT OR UPDATE OF tutor_id, start_at, end_at, status
    ON lessons
    FOR EACH ROW
    EXECUTE FUNCTION check_lesson_overlap();

-- ---------------------------------------------------------------------
-- Ограничение: не более двух тем на одно занятие
-- (обычное занятие — 1 тема, спаренное — 2 соседние темы).
-- ---------------------------------------------------------------------
CREATE OR REPLACE FUNCTION check_lesson_topic_limit()
RETURNS trigger AS $$
DECLARE
    v_count integer;
BEGIN
    SELECT count(*) INTO v_count
      FROM lesson_topic_assignments
     WHERE lesson_id = NEW.lesson_id;

    IF v_count >= 2 THEN
        RAISE EXCEPTION 'На занятие нельзя назначить более двух тем';
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_lesson_topic_limit ON lesson_topic_assignments;
CREATE TRIGGER trg_lesson_topic_limit
    BEFORE INSERT ON lesson_topic_assignments
    FOR EACH ROW
    EXECUTE FUNCTION check_lesson_topic_limit();

-- ---------------------------------------------------------------------
-- Отмена занятия и переназначение тем (cancel_lesson_and_reassign).
-- Выполняется в одной транзакции под блокировкой преподавателя.
-- ---------------------------------------------------------------------
CREATE OR REPLACE FUNCTION cancel_lesson_and_reassign(
    p_lesson_id bigint,
    p_tutor_id  bigint
) RETURNS void AS $$
DECLARE
    v_lesson     lessons%ROWTYPE;
    v_plan_id    bigint;
    v_student_id bigint;
    v_lesson_id  bigint;
    v_topic      RECORD;
    v_position   integer;
BEGIN
    -- Сериализация операций одного преподавателя.
    PERFORM id FROM user_accounts WHERE id = p_tutor_id FOR UPDATE;

    SELECT * INTO v_lesson
      FROM lessons
     WHERE id = p_lesson_id
       AND tutor_id = p_tutor_id
     FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Занятие % не найдено или недоступно', p_lesson_id;
    END IF;

    -- Идемпотентность повторного запроса отмены.
    IF v_lesson.status = 'CANCELLED' THEN
        RETURN;
    END IF;

    IF v_lesson.status = 'COMPLETED' THEN
        RAISE EXCEPTION 'Проведённое занятие нельзя отменить';
    END IF;

    v_student_id := v_lesson.student_id;

    -- План ученика, к которому относится занятие.
    SELECT DISTINCT pi.study_plan_id INTO v_plan_id
      FROM lesson_topic_assignments a
      JOIN plan_items pi ON pi.id = a.plan_item_id
     WHERE a.lesson_id = v_lesson.id
     LIMIT 1;

    UPDATE lessons
       SET status     = 'CANCELLED',
           version    = version + 1,
           updated_at = now()
     WHERE id = v_lesson.id;

    -- Назначения отменённого занятия возвращаются в очередь.
    DELETE FROM lesson_topic_assignments WHERE lesson_id = v_lesson.id;

    -- Перенос незавершённых незакреплённых тем на следующие занятия
    -- того же ученика и плана (до двух тем на занятие).
    IF v_plan_id IS NOT NULL THEN
        FOR v_topic IN
            SELECT pi.id
              FROM plan_items pi
             WHERE pi.study_plan_id = v_plan_id
               AND pi.completed = false
               AND NOT EXISTS (
                     SELECT 1
                       FROM lesson_topic_assignments a
                      WHERE a.plan_item_id = pi.id
                   )
             ORDER BY pi.position
        LOOP
            SELECT l.id INTO v_lesson_id
              FROM lessons l
             WHERE l.student_id = v_student_id
               AND l.status IN ('SCHEDULED', 'RESCHEDULED')
               AND l.start_at > now()
               AND (SELECT count(*) FROM lesson_topic_assignments a
                     WHERE a.lesson_id = l.id) < 2
             ORDER BY l.start_at
             LIMIT 1;

            IF NOT FOUND THEN
                EXIT; -- свободных слотов больше нет, темы остаются без даты
            END IF;

            SELECT COALESCE(max(position), -1) + 1 INTO v_position
              FROM lesson_topic_assignments
             WHERE lesson_id = v_lesson_id;

            INSERT INTO lesson_topic_assignments (lesson_id, plan_item_id, position, pinned)
            VALUES (v_lesson_id, v_topic.id, v_position, false);
        END LOOP;
    END IF;
END;
$$ LANGUAGE plpgsql;
