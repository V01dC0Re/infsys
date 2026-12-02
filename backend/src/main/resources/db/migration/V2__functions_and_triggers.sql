-- =====================================================================
-- PL/pgSQL: критические операции и проверки целостности (V2)
-- =====================================================================

-- ---------------------------------------------------------------------
-- Проверка пересечения интервалов занятий с учётом буфера преподавателя.
-- Только активные занятия занимают время в сетке.
-- ---------------------------------------------------------------------
CREATE FUNCTION check_lesson_overlap()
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
        RAISE EXCEPTION 'Занятие пересекается с другим занятием преподавателя (с учётом буфера)';
    END IF;

    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_lesson_overlap
    BEFORE INSERT OR UPDATE OF tutor_id, start_at, end_at, status
    ON lessons
    FOR EACH ROW
    EXECUTE FUNCTION check_lesson_overlap();

-- ---------------------------------------------------------------------
-- Отмена занятия и переназначение тем (cancel_lesson_and_reassign).
-- Выполняется в одной транзакции под блокировкой преподавателя.
-- ---------------------------------------------------------------------
CREATE FUNCTION cancel_lesson_and_reassign(
    p_lesson_id bigint,
    p_tutor_id  bigint
) RETURNS void AS $$
DECLARE
    v_lesson       lessons%ROWTYPE;
    v_plan_id      bigint;
    v_pending      bigint[];
    v_displaced    bigint[];
    v_next_lesson  bigint;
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

        SELECT min(study_plan_id), array_agg(id) FILTER (WHERE NOT completed)
            INTO v_plan_id, v_pending
            FROM plan_items
         WHERE lesson_id = p_lesson_id;

        IF EXISTS (
                SELECT 1
                    FROM plan_items item
                    JOIN study_plans plan ON plan.id = item.study_plan_id
                 WHERE item.lesson_id = p_lesson_id
                     AND (plan.student_id <> v_lesson.student_id OR item.study_plan_id <> v_plan_id)
        ) THEN
                RAISE EXCEPTION 'Все темы занятия должны относиться к одному плану этого ученика';
        END IF;

    UPDATE lessons
             SET status = 'CANCELLED',
                     version = version + 1
         WHERE id = p_lesson_id;

        UPDATE plan_items SET lesson_id = NULL WHERE lesson_id = p_lesson_id;

        IF v_pending IS NULL THEN
                RETURN;
        END IF;

        -- Сдвигаем группы из одной или двух тем до первого свободного урока.
        FOR v_next_lesson IN
                SELECT l.id
                    FROM lessons l
                 WHERE l.student_id = v_lesson.student_id
                     AND l.status = 'SCHEDULED'
                     AND l.start_at > greatest(v_lesson.start_at, now())
                     AND NOT EXISTS (
                                SELECT 1
                                    FROM plan_items item
                                 WHERE item.lesson_id = l.id
                                     AND (item.study_plan_id <> v_plan_id OR item.completed)
                     )
                 ORDER BY l.start_at, l.id
        LOOP
                WITH displaced AS (
                        UPDATE plan_items SET lesson_id = NULL WHERE lesson_id = v_next_lesson
                        RETURNING id
                )
                SELECT array_agg(id) INTO v_displaced FROM displaced;

                UPDATE plan_items SET lesson_id = v_next_lesson WHERE id = ANY (v_pending);

                EXIT WHEN v_displaced IS NULL;
                v_pending := v_displaced;
        END LOOP;
END;
$$ LANGUAGE plpgsql;
