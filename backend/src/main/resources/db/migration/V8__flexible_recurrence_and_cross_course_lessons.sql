-- =====================================================================
-- V8: Гибкое повторение занятий + объединение тем разных курсов
-- =====================================================================

ALTER TABLE recurring_rules
    ADD COLUMN recurrence_type text NOT NULL DEFAULT 'WEEKLY'
        CHECK (recurrence_type IN ('WEEKLY', 'INTERVAL_DAYS', 'MONTHLY')),
    ADD COLUMN interval_value integer NOT NULL DEFAULT 1
        CHECK (interval_value BETWEEN 1 AND 365),
    ADD COLUMN days_of_week text;

DO $$
DECLARE
    v_con text;
BEGIN
    SELECT conname
      INTO v_con
      FROM pg_constraint
     WHERE conrelid = 'student_lessons'::regclass
       AND contype = 'c'
       AND pg_get_constraintdef(oid) LIKE '%lesson_position%'
     LIMIT 1;
    IF v_con IS NOT NULL THEN
        EXECUTE format('ALTER TABLE student_lessons DROP CONSTRAINT %I', v_con);
    END IF;
END $$;

ALTER TABLE student_lessons
    ADD CONSTRAINT ck_student_lessons_lesson_position CHECK (lesson_position >= 0);

CREATE OR REPLACE FUNCTION cancel_lesson_and_reassign(
    p_lesson_id bigint,
    p_tutor_id bigint
) RETURNS void AS $$
DECLARE
    v_lesson       lessons%ROWTYPE;
    v_pending      bigint[];
    v_next_lesson  bigint;
    v_displaced    bigint[];
BEGIN
    PERFORM 1 FROM user_accounts WHERE id = p_tutor_id FOR UPDATE;

    SELECT *
      INTO v_lesson
      FROM lessons
     WHERE id = p_lesson_id
       AND tutor_id = p_tutor_id
     FOR UPDATE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Занятие % не найдено или недоступно', p_lesson_id;
    END IF;

    IF v_lesson.status = 'CANCELLED' THEN
        RETURN;
    END IF;

    IF v_lesson.status = 'COMPLETED' THEN
        RAISE EXCEPTION 'Проведённое занятие нельзя отменить';
    END IF;

    IF EXISTS (
        SELECT 1
          FROM student_lessons item
          JOIN student_courses course ON course.id = item.course_id
         WHERE item.lesson_id = p_lesson_id
           AND course.student_id <> v_lesson.student_id
    ) THEN
        RAISE EXCEPTION 'Все уроки занятия должны относиться к этому ученику';
    END IF;

    SELECT array_agg(id ORDER BY lesson_position, id) FILTER (WHERE state <> 'DONE')
      INTO v_pending
      FROM student_lessons
     WHERE lesson_id = p_lesson_id;

    UPDATE lessons
       SET status = 'CANCELLED',
           version = version + 1
     WHERE id = p_lesson_id;

    UPDATE student_lessons
       SET lesson_id = NULL,
           lesson_position = 0
     WHERE lesson_id = p_lesson_id;

    IF v_pending IS NULL THEN
        RETURN;
    END IF;

    FOR v_next_lesson IN
        SELECT l.id
          FROM lessons l
         WHERE l.student_id = v_lesson.student_id
           AND l.status = 'SCHEDULED'
           AND l.start_at > greatest(v_lesson.start_at, now())
           AND NOT EXISTS (
               SELECT 1
                 FROM student_lessons item
                WHERE item.lesson_id = l.id
                  AND item.state = 'DONE'
           )
         ORDER BY l.start_at, l.id
    LOOP
        SELECT array_agg(id ORDER BY lesson_position, id) INTO v_displaced
          FROM student_lessons
         WHERE lesson_id = v_next_lesson;

        UPDATE student_lessons
           SET lesson_id = NULL,
               lesson_position = 0
         WHERE lesson_id = v_next_lesson;

        UPDATE student_lessons item
           SET lesson_id = v_next_lesson,
               lesson_position = (t.ord - 1)::smallint
          FROM unnest(v_pending) WITH ORDINALITY AS t(id, ord)
         WHERE item.id = t.id;

        EXIT WHEN v_displaced IS NULL;
        v_pending := v_displaced;
    END LOOP;
END;
$$ LANGUAGE plpgsql;
