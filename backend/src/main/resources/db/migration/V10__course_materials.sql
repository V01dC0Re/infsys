-- =====================================================================
-- V10: материалы курса и урока вместо «рабочего места» и привязок к занятиям
--
-- 1. Доска и рабочее место занятия удалены: сцена доски больше не хранится.
-- 2. Материалы крепятся к курсу и уроку курса (шаблон и курс ученика),
--    а не к занятию календаря.
-- 3. Наследование:
--    * материалы урока шаблона видны в уроке ученика, ученик может скрыть
--      отдельный файл шаблона и добавить свои (дельта);
--    * материалы курса-шаблона наследуются курсом ученика как название
--      и описание: свои материалы курса полностью переопределяют набор
--      шаблона (override_materials), сброс возвращает наследование;
--    * пройденный урок фиксирует итоговый список файлов снимком.
--
-- Существующая таблица student_lesson_materials остаётся: её строки теперь
-- означают «свои материалы урока ученика» (данные не теряются).
-- =====================================================================

DROP TABLE IF EXISTS board_scenes;
DROP TABLE IF EXISTS lesson_materials;

ALTER TABLE student_courses
    ADD COLUMN override_materials boolean;

ALTER TABLE student_lesson_materials
    ADD COLUMN position integer NOT NULL DEFAULT 0;

-- Материалы курса-шаблона (уровень курса).
CREATE TABLE template_course_materials (
    template_id bigint  NOT NULL REFERENCES course_templates (id) ON DELETE CASCADE,
    material_id bigint  NOT NULL REFERENCES materials (id) ON DELETE CASCADE,
    position    integer NOT NULL CHECK (position >= 0),
    PRIMARY KEY (template_id, material_id)
);

CREATE INDEX idx_template_course_materials_material ON template_course_materials (material_id);

-- Материалы урока шаблона.
CREATE TABLE template_lesson_materials (
    template_lesson_id bigint  NOT NULL REFERENCES template_lessons (id) ON DELETE CASCADE,
    material_id        bigint  NOT NULL REFERENCES materials (id) ON DELETE CASCADE,
    position           integer NOT NULL CHECK (position >= 0),
    PRIMARY KEY (template_lesson_id, material_id)
);

CREATE INDEX idx_template_lesson_materials_material ON template_lesson_materials (material_id);

-- Материалы курса ученика: используются только при override_materials = true.
CREATE TABLE student_course_materials (
    course_id   bigint  NOT NULL REFERENCES student_courses (id) ON DELETE CASCADE,
    material_id bigint  NOT NULL REFERENCES materials (id) ON DELETE CASCADE,
    position    integer NOT NULL CHECK (position >= 0),
    PRIMARY KEY (course_id, material_id)
);

CREATE INDEX idx_student_course_materials_material ON student_course_materials (material_id);

-- Уроки ученика, которые скрыли унаследованный файл шаблона.
CREATE TABLE student_lesson_hidden_materials (
    student_lesson_id bigint NOT NULL REFERENCES student_lessons (id) ON DELETE CASCADE,
    material_id       bigint NOT NULL REFERENCES materials (id) ON DELETE CASCADE,
    PRIMARY KEY (student_lesson_id, material_id)
);

CREATE INDEX idx_student_lesson_hidden_materials_material
    ON student_lesson_hidden_materials (material_id);

-- Снимок материалов пройденного урока: итоговый список на момент прохождения.
CREATE TABLE student_lesson_material_snapshot (
    student_lesson_id bigint  NOT NULL REFERENCES student_lessons (id) ON DELETE CASCADE,
    material_id       bigint  NOT NULL REFERENCES materials (id) ON DELETE CASCADE,
    position          integer NOT NULL CHECK (position >= 0),
    inherited         boolean NOT NULL DEFAULT false,
    PRIMARY KEY (student_lesson_id, material_id)
);

CREATE INDEX idx_student_lesson_material_snapshot_material
    ON student_lesson_material_snapshot (material_id);
