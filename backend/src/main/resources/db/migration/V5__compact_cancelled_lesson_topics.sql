-- =====================================================================
-- V5: плотные lesson_position при переносе тем с отменяемого урока
--
-- V2 переносил только lesson_id, не трогая lesson_position. Если из пары
-- завершена тема в позиции 0, оставшаяся незавершённая тема переезжала
-- одна с lesson_position = 1. Следующее назначение второй темы на этот
-- урок выбирало позицию 1 и падало на uq_plan_items_lesson_position.
--
-- Теперь при снятии назначения позиция сбрасывается в 0, а при переносе
-- группы темы получают плотные позиции 0..n-1 в порядке, в котором они
-- были назначены на отменяемый урок.
--
-- Логика выбора следующего урока и статусные переходы не меняются.
-- =====================================================================

CREATE OR REPLACE FUNCTION cancel_lesson_and_reassign(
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

        -- Порядок важен: темы переносятся в том порядке, в котором были
        -- назначены на отменяемый урок.
        SELECT min(study_plan_id), array_agg(id ORDER BY lesson_position, id) FILTER (WHERE NOT completed)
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

        -- Снимаем назначения с отменяемого урока, сбрасывая позицию.
        UPDATE plan_items
           SET lesson_id = NULL,
               lesson_position = 0
         WHERE lesson_id = p_lesson_id;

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
                -- Запоминаем порядок тем, которые придётся освободить,
                -- и только потом снимаем их.
                SELECT array_agg(id ORDER BY lesson_position, id) INTO v_displaced
                    FROM plan_items
                 WHERE lesson_id = v_next_lesson;

                UPDATE plan_items
                   SET lesson_id = NULL,
                       lesson_position = 0
                 WHERE lesson_id = v_next_lesson;

                -- Плотные позиции 0..n-1 в порядке исходного массива.
                UPDATE plan_items item
                   SET lesson_id = v_next_lesson,
                       lesson_position = (t.ord - 1)::smallint
                  FROM unnest(v_pending) WITH ORDINALITY AS t(id, ord)
                 WHERE item.id = t.id;

                EXIT WHEN v_displaced IS NULL;
                v_pending := v_displaced;
        END LOOP;
END;
$$ LANGUAGE plpgsql;
