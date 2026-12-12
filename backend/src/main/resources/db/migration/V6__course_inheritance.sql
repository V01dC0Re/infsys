-- =====================================================================
-- V6: модель «курс ученика: своя структура, живой контент»
--     (docs/course-inheritance.md)
--
-- Правило модели: структура копируется один раз, контент наследуется
-- из шаблона до прохождения. Наследование — ссылка на урок шаблона,
-- а не копия контента; поверх ссылки лежит разреженный оверлей полей
-- ученика; при прохождении контент замораживается в снимке.
--
-- Оверлей и снимок — native-колонки, каждое поле отдельно:
--   NULL  — поле не переопределено (наследуется);
--   value — переопределено (пустая строка — «переопределено пустым»).
-- Снимок заполняется целиком в момент прохождения, поэтому NULL там
-- означает исходное пустое значение поля.
--
-- Переименования: study_plans -> student_courses, plan_items -> student_lessons,
-- template_topics -> template_lessons, plan_item_materials -> student_lesson_materials.
-- Данные остаются на месте, что сохраняет ссылки V2/V5-функций на
-- историческую схему (они заменяются ниже).
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. Урок шаблона (TemplateLesson)
-- ---------------------------------------------------------------------
ALTER TABLE template_topics RENAME TO template_lessons;

ALTER TABLE template_lessons
    RENAME CONSTRAINT template_topics_pkey TO template_lessons_pkey;
ALTER TABLE template_lessons
    RENAME CONSTRAINT template_topics_template_id_fkey TO template_lessons_template_id_fkey;
ALTER TABLE template_lessons
    RENAME CONSTRAINT uq_template_topics_order TO uq_template_lessons_order;

-- Уроки не удаляются физически: на них ссылаются уроки учеников
-- и пройденный прогресс.
ALTER TABLE template_lessons
    ADD COLUMN archived           boolean     NOT NULL DEFAULT false,
    ADD COLUMN content_updated_at timestamptz NOT NULL DEFAULT now();

-- ---------------------------------------------------------------------
-- 2. Курс ученика (StudentCourse)
-- ---------------------------------------------------------------------
ALTER TABLE study_plans RENAME TO student_courses;

ALTER TABLE student_courses
    RENAME CONSTRAINT study_plans_pkey TO student_courses_pkey;
ALTER TABLE student_courses
    RENAME CONSTRAINT study_plans_student_id_fkey TO student_courses_student_id_fkey;
ALTER TABLE student_courses
    RENAME CONSTRAINT study_plans_template_id_fkey TO student_courses_template_id_fkey;

-- Оверлей контента курса: каждое поле — отдельная колонка.
ALTER TABLE student_courses
    ADD COLUMN override_title       text,
    ADD COLUMN override_description text;

-- Своё название, введённое при создании курса, становится переопределением.
-- Совпадающее с шаблоном название переопределением не считаем: наследование
-- даёт ровно тот же результат.
UPDATE student_courses course
   SET override_title = course.title
 WHERE course.template_id IS NULL
    OR course.title <> (SELECT template.title
                          FROM course_templates template
                         WHERE template.id = course.template_id);

-- Курс без шаблона живёт только на оверлее, поэтому название у него
-- обязательно. У курса с шаблоном контент может быть полностью унаследован.
ALTER TABLE student_courses DROP COLUMN title;
ALTER TABLE student_courses
    ADD CONSTRAINT ck_student_courses_own_title
        CHECK (template_id IS NOT NULL OR override_title IS NOT NULL);

-- ---------------------------------------------------------------------
-- 3. Урок ученика (StudentLesson)
-- ---------------------------------------------------------------------
ALTER TABLE plan_items RENAME TO student_lessons;

ALTER TABLE student_lessons
    RENAME CONSTRAINT plan_items_pkey TO student_lessons_pkey;
ALTER TABLE student_lessons
    RENAME CONSTRAINT plan_items_study_plan_id_fkey TO student_lessons_course_id_fkey;
ALTER TABLE student_lessons
    RENAME CONSTRAINT plan_items_source_topic_id_fkey TO student_lessons_template_lesson_id_fkey;
ALTER TABLE student_lessons
    RENAME CONSTRAINT plan_items_lesson_id_fkey TO student_lessons_lesson_id_fkey;
ALTER TABLE student_lessons
    RENAME CONSTRAINT uq_plan_items_order TO uq_student_lessons_order;
ALTER TABLE student_lessons
    RENAME CONSTRAINT uq_plan_items_lesson_position TO uq_student_lessons_lesson_position;
ALTER TABLE student_lessons
    RENAME CONSTRAINT plan_items_position_check TO ck_student_lessons_position;
ALTER TABLE student_lessons
    RENAME CONSTRAINT plan_items_lesson_position_check TO ck_student_lessons_lesson_position;

ALTER TABLE student_lessons RENAME COLUMN study_plan_id TO course_id;
ALTER TABLE student_lessons RENAME COLUMN source_topic_id TO template_lesson_id;

-- Состояние вместо boolean completed, разреженный оверлей и снимок контента.
ALTER TABLE student_lessons
    ADD COLUMN state                    text NOT NULL DEFAULT 'PLANNED',
    ADD COLUMN override_title           text,
    ADD COLUMN override_description     text,
    ADD COLUMN override_duration_minutes integer,
    ADD COLUMN snapshot_title           text,
    ADD COLUMN snapshot_description     text,
    ADD COLUMN snapshot_duration_minutes integer,
    ADD COLUMN last_viewed_at           timestamptz;

-- Бейдж «обновлено преподавателем» (§7) сравнивает время изменения контента
-- шаблона со временем последнего просмотра урока учеником. Для перенесённых
-- строк моментом «просмотра» считаем текущий контент шаблона: иначе бейдж
-- горел бы у всех уроков сразу после назначения.
UPDATE student_lessons item
   SET last_viewed_at = COALESCE(
           (SELECT template.content_updated_at
              FROM template_lessons template
             WHERE template.id = item.template_lesson_id),
           now());

ALTER TABLE student_lessons
    ADD CONSTRAINT ck_student_lessons_state CHECK (state IN ('PLANNED', 'DONE')),
    ADD CONSTRAINT ck_student_lessons_override_duration
        CHECK (override_duration_minutes IS NULL OR override_duration_minutes > 0),
    ADD CONSTRAINT ck_student_lessons_snapshot_duration
        CHECK (snapshot_duration_minutes IS NULL OR snapshot_duration_minutes > 0);

-- Пройденный урок переходит в DONE. Его контент замораживается снимком:
-- ставим то, что видел ученик в схеме «до наследования» — заголовок и
-- описание строки урока плюс длительность из шаблона на момент переноса.
UPDATE student_lessons item
   SET state = 'DONE',
       snapshot_title       = item.title,
       snapshot_description = item.description,
       snapshot_duration_minutes = (SELECT template.duration_minutes
                                      FROM template_lessons template
                                     WHERE template.id = item.template_lesson_id)
 WHERE item.completed;

-- Свой урок (без ссылки) хранит контент целиком в оверлее (§4.5):
-- его сохранённые title и description остаются единственным источником.
UPDATE student_lessons item
   SET override_title       = item.title,
       override_description = item.description
 WHERE NOT item.completed
   AND item.template_lesson_id IS NULL;

-- Связанный запланированный урок наследует контент шаблона, поэтому его
-- сохранённая копия — потенциальное переопределение. Каждое поле переносим
-- отдельно и только когда оно РАСХОДИТСЯ с шаблоном: иначе наследование даст
-- ровно то же значение, а запись оверлея заморозила бы поле и навсегда
-- оторвала бы его от будущих правок шаблона (§6.3).
-- Внимание: в схеме до наследования title и description правились независимо,
-- поэтому сравнивать заголовок и переносить по нему описание нельзя.
UPDATE student_lessons item
   SET override_title = item.title
  FROM template_lessons template
 WHERE template.id = item.template_lesson_id
   AND NOT item.completed
   AND item.title IS DISTINCT FROM template.title;

UPDATE student_lessons item
   SET override_description = item.description
  FROM template_lessons template
 WHERE template.id = item.template_lesson_id
   AND NOT item.completed
   AND item.description IS DISTINCT FROM template.description;

-- Пройденный урок неизменен: переопределения на нём недоступны (§4.3).
UPDATE student_lessons
   SET override_title = NULL,
       override_description = NULL,
       override_duration_minutes = NULL
 WHERE state = 'DONE';

-- Копии контента в строке больше не нужны: контент либо наследуется,
-- либо лежит в оверлее, либо заморожен в снимке.
ALTER TABLE student_lessons DROP COLUMN title;
ALTER TABLE student_lessons DROP COLUMN description;
ALTER TABLE student_lessons DROP COLUMN completed;

-- Свой урок обязан иметь контент в оверлее: наследовать ему неоткуда.
-- Исключение — пройденный урок: у него контент заморожен в снимке, а оверлей
-- после прохождения не пишется (§4.3): отвязка пройденного урока только
-- обнуляет ссылку (§4.8).
ALTER TABLE student_lessons
    ADD CONSTRAINT ck_student_lessons_own_title
        CHECK (template_lesson_id IS NOT NULL OR override_title IS NOT NULL OR state = 'DONE'),
    ADD CONSTRAINT ck_student_lessons_override_title_not_blank
        CHECK (override_title IS NULL OR btrim(override_title) <> '');

-- ---------------------------------------------------------------------
-- 4. Скрытый урок шаблона (HiddenTemplateLesson)
-- ---------------------------------------------------------------------
CREATE TABLE hidden_template_lessons (
    course_id          bigint NOT NULL REFERENCES student_courses (id) ON DELETE CASCADE,
    template_lesson_id bigint NOT NULL REFERENCES template_lessons (id) ON DELETE CASCADE,
    PRIMARY KEY (course_id, template_lesson_id)
);

-- ---------------------------------------------------------------------
-- 5. Индексы после переименования
-- ---------------------------------------------------------------------
DROP INDEX IF EXISTS idx_study_plans_student;
DROP INDEX IF EXISTS idx_study_plans_template;
DROP INDEX IF EXISTS idx_plan_items_source;

CREATE INDEX idx_student_courses_student ON student_courses (student_id);
CREATE INDEX idx_student_courses_template ON student_courses (template_id);
CREATE INDEX idx_student_lessons_template ON student_lessons (template_lesson_id);
CREATE INDEX idx_student_lessons_course_order ON student_lessons (course_id, position);
CREATE INDEX idx_template_lessons_template ON template_lessons (template_id);
CREATE INDEX idx_hidden_template_lessons_template ON hidden_template_lessons (template_lesson_id);

-- =====================================================================
-- 6. Материалы урока ученика
-- =====================================================================
ALTER TABLE plan_item_materials RENAME TO student_lesson_materials;
ALTER TABLE student_lesson_materials RENAME COLUMN plan_item_id TO student_lesson_id;
ALTER TABLE student_lesson_materials
    RENAME CONSTRAINT plan_item_materials_pkey TO student_lesson_materials_pkey;
ALTER TABLE student_lesson_materials
    RENAME CONSTRAINT plan_item_materials_plan_item_id_fkey
    TO student_lesson_materials_student_lesson_id_fkey;
ALTER TABLE student_lesson_materials
    RENAME CONSTRAINT plan_item_materials_material_id_fkey
    TO student_lesson_materials_material_id_fkey;

DROP INDEX IF EXISTS idx_plan_item_materials_material;
CREATE INDEX idx_student_lesson_materials_material
    ON student_lesson_materials (material_id);

-- =====================================================================
-- 7. Функции, ссылавшиеся на историческую схему
-- =====================================================================
-- V2/V5 обращались к plan_items/study_plans по именам. Таблицы
-- переименованы, поэтому функции пересоздаются с новыми именами
-- (смысл и порядок действий не меняются).

CREATE OR REPLACE FUNCTION cancel_lesson_and_reassign(
    p_lesson_id bigint,
    p_tutor_id  bigint
) RETURNS void AS $$
DECLARE
    v_lesson       lessons%ROWTYPE;
    v_course_id    bigint;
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

        -- Порядок важен: уроки переносятся в том порядке, в котором были
        -- назначены на отменяемый урок.
        SELECT min(course_id), array_agg(id ORDER BY lesson_position, id) FILTER (WHERE state <> 'DONE')
            INTO v_course_id, v_pending
            FROM student_lessons
         WHERE lesson_id = p_lesson_id;

        IF EXISTS (
                SELECT 1
                    FROM student_lessons item
                    JOIN student_courses course ON course.id = item.course_id
                 WHERE item.lesson_id = p_lesson_id
                     AND (course.student_id <> v_lesson.student_id OR item.course_id <> v_course_id)
        ) THEN
                RAISE EXCEPTION 'Все уроки занятия должны относиться к одному курсу этого ученика';
        END IF;

    UPDATE lessons
             SET status = 'CANCELLED',
                     version = version + 1
         WHERE id = p_lesson_id;

        -- Снимаем назначения с отменяемого урока, сбрасывая позицию.
        UPDATE student_lessons
           SET lesson_id = NULL,
               lesson_position = 0
         WHERE lesson_id = p_lesson_id;

        IF v_pending IS NULL THEN
                RETURN;
        END IF;

        -- Сдвигаем группы из одного или двух уроков до первого свободного занятия.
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
                                     AND (item.course_id <> v_course_id OR item.state = 'DONE')
                     )
                 ORDER BY l.start_at, l.id
        LOOP
                -- Запоминаем порядок уроков, которые придётся освободить,
                -- и только потом снимаем их.
                SELECT array_agg(id ORDER BY lesson_position, id) INTO v_displaced
                    FROM student_lessons
                 WHERE lesson_id = v_next_lesson;

                UPDATE student_lessons
                   SET lesson_id = NULL,
                       lesson_position = 0
                 WHERE lesson_id = v_next_lesson;

                -- Плотные позиции 0..n-1 в порядке исходного массива.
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