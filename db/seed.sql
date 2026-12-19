-- =====================================================================
-- Демонстрационные данные: шаблоны курсов, ученики с курсами и расписание.
--
-- Скрипт предполагает ПУСТУЮ базу (схема V6). Связка:
--   ./run.sh reset   # очистить
--   ./run.sh seed    # наполнить
--
-- Данные согласованы с моделью наследования (docs/course-inheritance.md):
--   * у связанного урока переопределения есть только там, где значение
--     отличается от шаблона — иначе оно «замерзло» бы навсегда;
--   * у пройденного урока заполнен снимок, оверлей пуст;
--   * у своего урока и своего курса контент лежит целиком в оверлее.
-- =====================================================================

-- Служебная временная таблица не должна шуметь в выводе.
SET client_min_messages = warning;

-- Наполняем только пустую базу: иначе идентификаторы и связи разъедутся.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM user_accounts) THEN
        RAISE EXCEPTION 'В базе уже есть данные. Сначала очистите её: ./run.sh reset';
    END IF;
END $$;

-- Опорная точка расписания: полночь текущего дня в московском времени.
DROP TABLE IF EXISTS seed_day;
CREATE TEMP TABLE seed_day AS
SELECT ((date_trunc('day', now() AT TIME ZONE 'Europe/Moscow')) AT TIME ZONE 'Europe/Moscow') AS midnight;

-- ---------------------------------------------------------------------
-- 1. Преподаватель
-- ---------------------------------------------------------------------
INSERT INTO user_accounts (id, email, password_hash, buffer_minutes)
VALUES (1, 'demo@example.test', '{noop}demo', 5);

-- ---------------------------------------------------------------------
-- 2. Ученики (8)
-- ---------------------------------------------------------------------
INSERT INTO student_profiles (id, tutor_id, first_name, last_name, notes) VALUES
    (1, 1, 'Анна',   'Соколова',  '8 класс, готовится к ОГЭ'),
    (2, 1, 'Марк',   'Ким',       '9 класс, сильная база, олимпиады'),
    (3, 1, 'Ирина',  'Петрова',   '11 класс, профильный ЕГЭ'),
    (4, 1, 'Никита', 'Орлов',     '7 класс, догоняет программу'),
    (5, 1, 'Егор',   'Волков',    '8 класс, геометрия хромает'),
    (6, 1, 'София',  'Литвинова', '10 класс, логарифмы с нуля'),
    (7, 1, 'Кирилл', 'Морозов',   '11 класс, повторение к ЕГЭ'),
    (8, 1, 'Дарья',  'Белова',    '6 класс, только начала заниматься');

-- ---------------------------------------------------------------------
-- 3. Шаблоны курсов и их уроки (4 шаблона, 14 уроков, 2 архивных)
-- ---------------------------------------------------------------------
INSERT INTO course_templates (id, tutor_id, title, description) VALUES
    (1, 1, 'Алгебра: базовый курс',   'Базовый курс по алгебре для 8 класса'),
    (2, 1, 'Геометрия: планиметрия',  'Треугольники, четырёхугольники, окружности'),
    (3, 1, 'ЕГЭ математика: профиль', 'Подготовка к профильному ЕГЭ'),
    (4, 1, 'Логарифмы и степени',     NULL);

INSERT INTO template_lessons
    (id, template_id, position, title, description, archived) VALUES
    (1,  1, 0, 'Линейные уравнения',              'Решение линейных уравнений с одной переменной', false),
    (2,  1, 1, 'Квадратные уравнения',            'Дискриминант, теорема Виета',                   false),
    (3,  1, 2, 'Неравенства',                     'Линейные и квадратные неравенства',             false),
    (4,  1, 3, 'Текстовые задачи',                'Задачи на движение и работу',                   true),
    (5,  1, 4, 'Системы уравнений',               'Подстановка и сложение',                        false),
    (6,  2, 0, 'Признаки равенства треугольников', NULL,                                           false),
    (7,  2, 1, 'Окружность и вписанные углы',     'Центральные и вписанные углы',                  false),
    (8,  2, 2, 'Теорема Пифагора',                'Прямая и обратная теорема',                     false),
    (9,  3, 0, 'Показательные уравнения',         'Сведение к одному основанию',                   false),
    (10, 3, 1, 'Логарифмические уравнения',       'Свойства логарифмов, ОДЗ',                      false),
    (11, 3, 2, 'Производная и её приложения',     'Касательная, экстремумы, монотонность',         false),
    (12, 3, 3, 'Стереометрия: объёмы',            'Призма, пирамида, цилиндр',                     true),
    (13, 4, 0, 'Свойства логарифмов',             NULL,                                           false),
    (14, 4, 1, 'Логарифмические неравенства',     'Метод рационализации',                          false);

-- ---------------------------------------------------------------------
-- 4. Правило повторения (София, еженедельно)
-- ---------------------------------------------------------------------
INSERT INTO recurring_rules (id, student_id, day_of_week, local_time, timezone, duration_minutes, starts_on, ends_on)
VALUES (1, 6, 6, time '10:00', 'Europe/Moscow', 60, current_date, current_date + 90);

-- ---------------------------------------------------------------------
-- 5. Занятия (17): прошедшие, будущие, отменённое, перенесённое
-- ---------------------------------------------------------------------
INSERT INTO lessons
    (id, tutor_id, student_id, recurring_rule_id, source_instance_date, start_at, end_at,
     status, homework_checked, materials_ready, links_attached, homework_formulated, preparation_updated_at)
SELECT id, 1, student_id, recurring_rule_id,
       CASE WHEN recurring_rule_id IS NULL THEN NULL ELSE (current_date + 7) END,
       (SELECT midnight FROM seed_day) + day_offset * interval '1 day' + hour_start * interval '1 hour',
       (SELECT midnight FROM seed_day) + day_offset * interval '1 day'
           + (hour_start + duration_hours) * interval '1 hour',
       status, homework_checked, materials_ready, links_attached, homework_formulated,
       CASE WHEN status = 'CANCELLED' THEN NULL
            ELSE (SELECT midnight FROM seed_day) + day_offset * interval '1 day'
                 + (hour_start + duration_hours) * interval '1 hour'
       END
  FROM (VALUES
    -- Прошедшие занятия
    (1,  1, NULL::bigint, -21, 10, 1.0, 'COMPLETED',   true,  true,  true,  true),
    (2,  2, NULL,         -21, 12, 1.0, 'COMPLETED',   true,  true,  false, true),
    (3,  1, NULL,         -14, 10, 1.0, 'COMPLETED',   true,  false, true,  true),
    (4,  3, NULL,         -14, 12, 1.5, 'COMPLETED',   true,  true,  true,  false),
    (5,  1, NULL,          -7, 10, 1.0, 'COMPLETED',   false, true,  false, false),
    (6,  2, NULL,          -7, 12, 1.0, 'CANCELLED',   false, false, false, false),
    (7,  4, NULL,          -7, 15, 1.0, 'COMPLETED',   true,  true,  true,  true),
    (8,  5, NULL,          -3, 16, 1.0, 'RESCHEDULED', false, false, false, false),
    -- Будущие занятия
    (9,  1, NULL,           1, 10, 1.0, 'SCHEDULED',   false, false, false, false),
    (10, 2, NULL,           1, 12, 1.0, 'SCHEDULED',   false, true,  false, false),
    (11, 3, NULL,           2, 15, 1.5, 'SCHEDULED',   false, false, false, false),
    (12, 4, NULL,           3, 11, 1.0, 'SCHEDULED',   false, false, false, false),
    (13, 1, NULL,           5, 10, 1.0, 'SCHEDULED',   false, false, true,  false),
    (14, 5, NULL,           5, 14, 1.0, 'SCHEDULED',   false, false, false, false),
    (15, 6, 1,              7, 10, 1.0, 'SCHEDULED',   false, false, false, false),
    (16, 7, NULL,          10, 12, 1.5, 'SCHEDULED',   false, false, false, false),
    (17, 1, NULL,          14, 10, 1.0, 'SCHEDULED',   false, false, false, false)
  ) AS t(id, student_id, recurring_rule_id, day_offset, hour_start, duration_hours,
         status, homework_checked, materials_ready, links_attached, homework_formulated);

-- ---------------------------------------------------------------------
-- 6. Курсы учеников (10)
-- ---------------------------------------------------------------------
INSERT INTO student_courses (id, student_id, template_id, override_title, override_description) VALUES
    (1,  1, 1,    NULL,                             NULL),                        -- Анна: всё из шаблона
    (2,  1, 2,    NULL,                             'Свой план по геометрии'),    -- Анна: своё описание курса
    (3,  2, 1,    NULL,                             NULL),                        -- Марк
    (4,  2, NULL, 'Марк: разбор олимпиадных задач', 'Собственная программа'),     -- Марк: свой курс
    (5,  3, 3,    NULL,                             NULL),                        -- Ирина: ЕГЭ
    (6,  4, 1,    NULL,                             NULL),                        -- Никита
    (7,  4, NULL, 'Никита: геометрия на пальцах',   NULL),                        -- Никита: свой курс
    (8,  5, 2,    NULL,                             NULL),                        -- Егор
    (9,  6, 4,    'Логарифмы: с нуля',              NULL),                        -- София: своё название
    (10, 7, 3,    NULL,                             'Повторение перед экзаменом'); -- Кирилл

-- Скрытый урок: Анна убрала из курса 2 урок «Окружность и вписанные углы» (TL 7).
INSERT INTO hidden_template_lessons (course_id, template_lesson_id) VALUES (2, 7);

-- ---------------------------------------------------------------------
-- 7. Уроки курсов (30)
-- ---------------------------------------------------------------------
INSERT INTO student_lessons
    (id, course_id, template_lesson_id, lesson_id, lesson_position, position, state,
     override_title, override_description, snapshot_title, snapshot_description) VALUES
    -- Курс 1: Анна, алгебра. Пройдены два урока, третий переименован, есть свой урок.
    (1,  1, 1,    1,  0, 0,  'DONE',    NULL,                             NULL,
     'Линейные уравнения',      'Решение линейных уравнений с одной переменной'),
    (2,  1, 2,    3,  0, 1,  'DONE',    NULL,                             NULL,
     'Квадратные уравнения',     'Дискриминант, теорема Виета'),
    (3,  1, 3,    13, 0, 2,  'PLANNED', 'Неравенства: метод интервалов',  NULL,
     NULL, NULL),
    (4,  1, NULL, 13, 1, 3,  'PLANNED', 'Разбор ошибок контрольной',      'Индивидуальный разбор',
     NULL, NULL),

    -- Курс 2: Анна, геометрия. Урока «Окружность» нет — он скрыт.
    (5,  2, 6,    5,  0, 0,  'PLANNED', NULL,                             NULL,
     NULL, NULL),
    (6,  2, 8,    17, 0, 1,  'PLANNED', NULL,                             NULL,
     NULL, NULL),

    -- Курс 3: Марк. Пройденный урок, пустое описание, спаренное занятие.
    (7,  3, 1,    2,  0, 0,  'DONE',    NULL,                             NULL,
     'Линейные уравнения',       NULL),
    (8,  3, 2,    10, 0, 1,  'PLANNED', NULL,                             '',
     NULL, NULL),
    (9,  3, 3,    10, 1, 2,  'PLANNED', NULL,                             NULL,
     NULL, NULL),
    (10, 3, 5,    NULL, 0, 3,'PLANNED', NULL,                             NULL,
     NULL, NULL),

    -- Курс 4: свой курс Марка — контент целиком в оверлее.
    (11, 4, NULL, NULL, 0, 0,  'PLANNED', 'Комбинаторика',              'Правило произведения',
     NULL, NULL),
    (12, 4, NULL, NULL, 0, 1,  'PLANNED', 'Инварианты',                 NULL,
     NULL, NULL),

    -- Курс 5: Ирина, ЕГЭ. Пройден урок, пустое описание.
    (13, 5, 9,    4,  0, 0,  'DONE',    NULL,                             NULL,
     'Показательные уравнения',  'Сведение к одному основанию'),
    (14, 5, 10,   11, 0, 1,  'PLANNED', NULL,                             NULL,
     NULL, NULL),
    (15, 5, 11,   NULL, 0, 2,'PLANNED', NULL,                            '',
     NULL, NULL),

    -- Курс 6: Никита, алгебра. Смешанный прогресс; последний урок остался
    -- у ученика после архивации «Текстовых задач» в шаблоне (§4.8).
    (16, 6, 1,    7,  0, 0,  'DONE',    NULL,                             NULL,
     'Линейные уравнения',       NULL),
    (17, 6, 2,    12, 0, 1,  'PLANNED', NULL,                             NULL,
     NULL, NULL),
    (18, 6, 3,    NULL, 0, 2,'PLANNED', NULL,                             NULL,
     NULL, NULL),
    (19, 6, 5,    NULL, 0, 3, 'DONE',    NULL,                             NULL,
     'Системы уравнений',        NULL),
    (30, 6, 4,    NULL, 0, 4, 'PLANNED', NULL,                             NULL,
     NULL, NULL),

    -- Курс 7: свой курс Никиты.
    (20, 7, NULL, NULL, 0, 0,  'PLANNED', 'Подобие треугольников',      'Коэффициент подобия',
     NULL, NULL),
    (21, 7, NULL, NULL, 0, 1,  'PLANNED', 'Площади фигур',              NULL,
     NULL, NULL),

    -- Курс 8: Егор, геометрия.
    (22, 8, 6,    8,  0, 0,  'DONE',    NULL,                             NULL,
     'Признаки равенства треугольников', NULL),
    (23, 8, 7,    14, 0, 1,  'PLANNED', NULL,                             NULL,
     NULL, NULL),
    (24, 8, 8,    NULL, 0, 2,'PLANNED', NULL,                             NULL,
     NULL, NULL),

    -- Курс 9: София, логарифмы.
    (25, 9, 13,   15, 0, 0,  'PLANNED', 'Свойства логарифмов (упрощённо)', NULL,
     NULL, NULL),
    (26, 9, 14,   NULL, 0, 1,'PLANNED', NULL,                             NULL,
     NULL, NULL),

    -- Курс 10: Кирилл, повторение к ЕГЭ.
    (27, 10, 9,   16, 0, 0,  'PLANNED', NULL,                             NULL,
     NULL, NULL),
    (28, 10, 10,  NULL, 0, 1,'PLANNED', NULL,                             NULL,
     NULL, NULL),
    (29, 10, 11,  NULL, 0, 2,'PLANNED', NULL,                             NULL,
     NULL, NULL);

-- ---------------------------------------------------------------------
-- 8. Материалы: библиотека, привязка к курсам и урокам, наследование
--
-- Файлы в этом наборе — только метаданные: демо-скрипт не кладёт блобы
-- в хранилище. Метаданные показывают модель:
--   * шаблон курса 1 и его уроки 1–2 имеют материалы;
--   * курс 1 переопределяет набор курса (override_materials), курс 3
--     наследует материалы шаблона;
--   * урок 3 курса 1 скрывает один файл шаблона, у пройденных уроков 1–2
--     список зафиксирован снимком.
-- ---------------------------------------------------------------------
INSERT INTO materials (id, owner_id, original_name, storage_key, mime_type, size_bytes, status) VALUES
    (1, 1, 'Конспект: линейные уравнения.pdf', 'seed-linear-equations.pdf', 'application/pdf', 245760, 'READY'),
    (2, 1, 'Памятка: дискриминант.txt',        'seed-discriminant.txt',    'text/plain',      2048,   'READY'),
    (3, 1, 'Разбор: метод интервалов.pdf',     'seed-intervals.pdf',       'application/pdf', 180224, 'READY'),
    (4, 1, 'Своя подборка задач.txt',          'seed-own-tasks.txt',       'text/plain',      4096,   'READY');

-- Материалы курса-шаблона «Алгебра: базовый курс» (id 1).
INSERT INTO template_course_materials (template_id, material_id, position) VALUES
    (1, 1, 0),
    (1, 2, 1);

-- Материалы уроков шаблона.
INSERT INTO template_lesson_materials (template_lesson_id, material_id, position) VALUES
    (1, 1, 0),
    (2, 2, 0),
    (3, 3, 0);

-- Курс 1 (Анна, алгебра) переопределяет набор материалов курса.
UPDATE student_courses SET override_materials = true WHERE id = 1;
INSERT INTO student_course_materials (course_id, material_id, position) VALUES
    (1, 4, 0);

-- Урок 4 курса 1 — свой урок: материал добавлен ученику.
INSERT INTO student_lesson_materials (student_lesson_id, material_id, position) VALUES
    (4, 4, 0);

-- Урок 3 курса 1 скрывает унаследованный «Разбор: метод интервалов».
INSERT INTO student_lesson_hidden_materials (student_lesson_id, material_id) VALUES
    (3, 3);

-- Пройденные уроки 1 и 2 курса 1: список зафиксирован снимком.
INSERT INTO student_lesson_material_snapshot
    (student_lesson_id, material_id, position, inherited) VALUES
    (1, 1, 0, true),
    (2, 2, 0, true);

-- ---------------------------------------------------------------------
-- 8. Сброс последовательностей после явных идентификаторов
-- ---------------------------------------------------------------------
SELECT setval(pg_get_serial_sequence('user_accounts',     'id'), (SELECT max(id) FROM user_accounts));
SELECT setval(pg_get_serial_sequence('student_profiles',  'id'), (SELECT max(id) FROM student_profiles));
SELECT setval(pg_get_serial_sequence('course_templates',  'id'), (SELECT max(id) FROM course_templates));
SELECT setval(pg_get_serial_sequence('template_lessons',  'id'), (SELECT max(id) FROM template_lessons));
SELECT setval(pg_get_serial_sequence('student_courses',   'id'), (SELECT max(id) FROM student_courses));
SELECT setval(pg_get_serial_sequence('student_lessons',   'id'), (SELECT max(id) FROM student_lessons));
SELECT setval(pg_get_serial_sequence('lessons',           'id'), (SELECT max(id) FROM lessons));
SELECT setval(pg_get_serial_sequence('recurring_rules',   'id'), (SELECT max(id) FROM recurring_rules));
SELECT setval(pg_get_serial_sequence('materials',         'id'), (SELECT max(id) FROM materials));

DROP TABLE IF EXISTS seed_day;
