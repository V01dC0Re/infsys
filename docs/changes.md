# Подробное описание реализованных изменений (Этапы 1–7)

> Чистка карточки занятия в календаре (поверх этапа 7): см. «Карточка занятия» ниже.

Этап 7 устраняет ложное завершение тем на будущих занятиях, добавляет автоматическую
хронологическую сортировку тем внутри курса, выбор курса и автозаполнение тем при создании
разовых и регулярных занятий, а также поддержку нескольких графиков с разными курсами и
периодичностью в одном правиле расписания.

---

## Этап 8: материалы на уровне курса и урока, без доски

«Рабочее место урока» и доска удалены: страница `/lessons/:id`, модуль `workspace` и таблица
`board_scenes` (миграция `V10`). Страница «Подготовка к занятиям» осталась.

Материалы переехали с занятий календаря на курс и урок курса:
`template_course_materials`, `template_lesson_materials`, `student_course_materials`,
`student_lesson_hidden_materials` и `student_lesson_material_snapshot`; `lesson_materials` дропнута.
Урок ученика получает файлы урока шаблона, может скрыть отдельный файл и добавить свои;
курс ученика переопределяет набор курса-шаблона целиком (сброс возвращает наследование);
пройденный урок фиксирует список файлов снимком. Новые эндпоинты:
`/templates/{id}/materials/{materialId}`, `/templates/{id}/lessons/{lessonId}/materials/{materialId}`,
`/courses/{id}/materials/{materialId}`, `/courses/{id}/lessons/{lessonId}/materials/{materialId}`;
старые привязки к занятиям и доске удалены.

Фронтенд: удалены `LessonWorkspacePage` и зависимость `@excalidraw/excalidraw`, добавлен
компонент `LessonMaterials` (блок материалов курса и урока в шаблонах и учениках), на «Библиотеке
материалов» — прикрепление файла к курсу или уроку курса. Демо-данные (`db/seed.sql`) наполнены
материалами: наследуемыми, скрытым, своим и снимком пройденного урока.

---

## Чистка карточки занятия в календаре

### Frontend (`CalendarPage`, `styles.css`)

- **Первая строка — только имя ученика.** Время, статус (`Запланирован`) и значок повтора
  убраны из карточки: время читается по сетке, статус — по цвету и легенде.
- **Вторая строка — темы занятия** (как и было). Текст обрезается по целым строкам:
  высота блока кратна `line-height`, а число строк задаётся container query по высоте
  карточки (на получасовом занятии темы скрыты, остаётся имя).
- **Подсказка при наведении** (`title`) содержит время, статус, признак регулярности,
  имя ученика и темы.
- Удалены неиспользуемые классы `.fc-lesson-head`, `.fc-lesson-state`, `.fc-lesson-topics`,
  `.fc-lesson-repeat`.

---


## Этап 7: хронологический порядок курсов, привязка курсов при планировании и защита от преждевременного завершения

### Миграция `V9__recurring_rule_course.sql`

- В `recurring_rules` добавлена колонка `course_id` (`REFERENCES student_courses(id) ON DELETE SET NULL`),
  благодаря чему регулярное правило может автоматически назначать следующие темы выбранного курса.

### Backend (`StudentCourseService`, `LessonApplicationService`, `RecurringRuleService`)

- **Защита пройденных тем (`LESSON_LOCKED`)**: запрещено переносить уже завершённую (`DONE`) тему
  на другое будущее непроведённое занятие (`assignLessonToClass`, `assignClassTopics`).
- **Хронологическая автоперестройка тем (`syncCourseOrderBySchedule`)**: при назначении тем на занятия,
  снятии, переносе, отмене или обмене (`swap`) незавершённые (`PLANNED`) сегменты между
  фиксированными `DONE`-разделителями автоматически выстраиваются в порядке времени привязанных занятий.
- **Эндпоинты автораспределения и выравнивания**: добавлены `POST /api/v1/courses/{courseId}/sync-order`
  и `POST /api/v1/courses/{courseId}/distribute?rebalance=`.
- **Выбор курса при создании урока и регулярного графика**:
  `POST /api/v1/lessons` принимает `courseId` и `fillUpcomingEmpty` (подставляет следующую свободную
  тему в созданное занятие и последующие пустые занятия ученика);
  `POST /api/v1/recurring-rules` и `POST /api/v1/recurring-rules/batch` принимают `courseId` для
  каждого графика/дня и чередуют темы одного курса строго в календарном порядке по всем созданным правилам.

### Frontend (`LessonCreateModal`, `StudentsPage`, `LessonDetailsModal`, `CalendarPage`)

- В модалке создания урока (`LessonCreateModal.jsx`) добавлен выбор курса ученика и автопродолжения
  для разовых занятий, а для регулярных — несколько независимых графиков повторения и выбор курса на график или день недели.
- На странице ученика (`StudentsPage.jsx`) заблокирован чекбокс преждевременного завершения темы,
  привязанной к будущему непроведённому занятию, бейдж занятия различает статусы (`запланировано` / `проведено` / `отменено`),
  а также добавлены кнопки «Распределить по расписанию» и «Упорядочить по датам».
- В `LessonDetailsModal.jsx` запрещено добавлять уже пройденные темы из других уроков на будущее
  занятие, а досрочное нажатие «Проведено» требует явного подтверждения.

---

## Этап 6: гибкое повторение, кросс-курсовые занятия и обмен (swap)

### Миграция `V8__flexible_recurrence_and_cross_course_lessons.sql`

- В `recurring_rules` добавлены `recurrence_type` (`WEEKLY`, `INTERVAL_DAYS`, `MONTHLY`),
  `interval_value` и `days_of_week` (список дней недели, совместимый с `day_of_week` и `db/seed.sql`).
- В `student_lessons` ослаблено ограничение `lesson_position >= 0` (снят лимит в 2 урока на занятие),
  а PL/pgSQL-функция `cancel_lesson_and_reassign` переносит на последующие занятия все незавершённые
  темы ученика независимо от того, к каким его курсам они относятся.

### Backend и Frontend

- **Гибкое расписание**: `RecurringRuleService` поддерживает `WEEKLY` по нескольким дням
  (например, Пн и Ср, раз в 1/2/N недель), `INTERVAL_DAYS` и `MONTHLY`, плюс пакетное создание
  `POST /api/v1/recurring-rules/batch` для случаев, когда у ученика разное время или длительность в разные дни недели.
- **Google-подобное выделение в календаре**: в `CalendarPage.jsx` включено выделение мышью
  (`selectable`, `selectMirror`, шаг `15 мин`, фоновый рендер свободных окон `display: 'background'`),
  сразу подставляющее время начала и длительность в `LessonCreateModal.jsx`.
- **Темы разных курсов и обмен занятий**: в `StudentCourseService` снят запрет `COURSE_MISMATCH`,
  в `LessonTopicSummary` и API добавлен контекст курса (`courseId`, `courseTitle`).
  В `LessonSwapService` / `LessonSwapController` добавлен `POST /api/v1/lessons/{lessonId}/swap` —
  время занятий остаётся на своих местах, а привязанные уроки курсов (вместе с их материалами),
  прямые материалы занятия, чек-лист подготовки и сцена доски атомарно меняются местами.
  В UI обмен доступен изtoolbar календаря («Поменять местами»), модалки занятия и карточки ученика.

---

Этап 5 достраивает оставшиеся продуктовые модули без включения аутентификации
(демо-режим `TutorContext` / `permitAll()` сохранён): регулярное расписание,
дашборд подготовки к урокам, библиотеку материалов с дисковой квотой и рабочее
место урока со встроенной доской Excalidraw.

Этапы 1 и 2: поверх базового скелета и экрана подбора окон (`SlotFinder`) реализован полный
жизненный цикл урока, управление профилями учеников, библиотека мастер-шаблонов курсов
и индивидуальные учебные планы с двусторонней привязкой тем и спаренными уроками.

Этап 3 заменяет учебные планы моделью курса ученика из `docs/course-inheritance.md`:
структура копируется из шаблона один раз, контент наследуется до прохождения.
Разделы ниже описывают историю решений; актуальная карта backend — в `backend-guide.md`.

---

## Этап 5: регулярное расписание, подготовка к уроку, материалы и доска

Поверх существующей схемы `V1–V7` (без новых миграций) реализованы три функциональных контура.

### 1. Регулярное расписание (`schedule`)

- **`RecurringRuleService` и `RecurringRuleController`** (`/api/v1/recurring-rules`):
  - `GET /recurring-rules?studentId=` — список активных правил (всех или по ученику);
  - `POST /recurring-rules` — создание еженедельного правила с проверкой буфера/пересечений
    и немедленной генерацией экземпляров на горизонт 90 дней (`app.recurring-horizon-days`);
  - `POST /recurring-rules/{id}/extend` — догенерация недостающих будущих уроков;
  - `DELETE /recurring-rules/{id}?cancelFuture=` — удаление правила (при `cancelFuture=true`
    отменяет будущие незавершённые уроки через `LessonCancellation`).
- **`RecurringHorizonScheduler`** (`@EnableScheduling`) раз в 6 часов продлевает активные правила.
- На фронтенде в `LessonCreateModal.jsx` появился переключатель «Разовое занятие / Повторять еженедельно»,
  а в сайдбаре `CalendarPage.jsx` — список правил с кнопками продления и удаления.

### 2. Ежедневная подготовка к урокам (`preparation`)

- **`PreparationService` и `PreparationController`** (`/api/v1/preparation`):
  - `GET /preparation?date=YYYY-MM-DD` — активные уроки выбранного дня (`SCHEDULED`/`RESCHEDULED`),
    привязанные темы, 4 флага готовности (`homeworkChecked`, `materialsReady`,
    `linksAttached`, `homeworkFormulated`) и сводный процент готовности;
  - `PATCH /preparation/lessons/{lessonId}` — обновление чек-листа под `TutorLock` с проверкой `version`.
- В интерфейсе добавлена страница `PreparationPage.jsx` (`/preparation`) с быстрым выбором
  «Сегодня / Завтра», прогресс-баром готовности и чек-боксами по каждому занятию.

### 3. Материалы, квота и рабочее место с доской (`materials`, `workspace`)

- **`MaterialService` и `MaterialController`**:
  - Загрузка (`POST /materials`, лимит файла 50 МБ), квота на преподавателя 1 ГБ
    (`app.materials.quota-bytes`, `409 QUOTA_EXCEEDED`), двухфазная запись `PENDING → READY`,
    очистка незавершённых артефактов при старте (`MaterialCleanupRunner`);
  - Безопасная отдача (`GET /materials/{id}/file?download=`): `inline` только для белого списка
    (`application/pdf`, `image/jpeg`, `image/png`, `text/plain`, `text/markdown`), остальные типы —
    строго `attachment` (`application/octet-stream`);
  - Прикрепление к урокам расписания (`/materials/{id}/lessons/{lessonId}`) и урокам курса
    (`/materials/{id}/course-lessons/{studentLessonId}`, `GET /course-lessons/{studentLessonId}/materials`).
- **`WorkspaceService` и `WorkspaceController`**:
  - `GET /lessons/{lessonId}/workspace` — агрегат занятия, чек-листа, тем, объединённого
    списка материалов (с пометкой источника `LESSON` / `COURSE_LESSON`) и сцены доски;
  - `PUT /lessons/{lessonId}/board` — сохранение JSONB-сцены (`board_scenes`) с оптимистичной
    блокировкой `version` (`409 VERSION_CONFLICT`).
- Во фронтенде добавлены `MaterialsPage.jsx` (`/materials`), модалка предпросмотра
  `MaterialPreviewModal.jsx`, прикрепление материалов к урокам курса (`CourseLessonMaterials.jsx`
  на `StudentsPage.jsx`) и рабочее место `LessonWorkspacePage.jsx` (`/lessons/:lessonId`)
  со встроенной доской `@excalidraw/excalidraw`.

---

## Этап 4: чистка урока

Из урока шаблона и урока курса убраны поля, которые не участвуют в модели наследования
и тянули за собой лишний API: длительность урока, приоритет, инфраструктура бейджа
«обновлено преподавателем» и ссылка на внешнюю доску ученика. Взамен введены серверные
запреты для пройденных уроков.

### Миграция `V7__drop_lesson_duration_priority_and_board_url.sql`

| Таблица | Удалено | Причина |
| --- | --- | --- |
| `template_lessons` | `duration_minutes`, `content_updated_at` | длительность урока не входит в модель; время изменения контента кормило только бейдж |
| `student_lessons` | `priority`, `override_duration_minutes`, `snapshot_duration_minutes`, `last_viewed_at` | приоритет — отдельная удалённая фича, остальное — длительность и бейдж |
| `student_profiles` | `board_url` | внешняя доска ученика удалена, внутренняя (`board_scenes`) осталась |

Зависимые CHECK-ограничения (`template_topics_duration_minutes_check`,
`ck_student_lessons_override_duration`, `ck_student_lessons_snapshot_duration`)
удаляются вместе с колонками. Длительность занятия в расписании (`lessons`,
`recurring_rules`) не тронута. V1–V6 не переписываются, `db/reset.sql` не меняется.

### API

Удалены поля `durationMinutes`, `durationOverridden`, `contentUpdatedAt`, `priority`,
`lastViewedAt`, `updatedByTemplate`, `boardUrl`, `studentBoardUrl` и входные поля
`durationMinutes` / `priority`. Удалены эндпоинты
`PATCH /courses/{courseId}/lessons/{lessonId}/priority` и
`POST /courses/{courseId}/lessons/{lessonId}/view` вместе с сервисными методами
и DTO-рекордом `UpdatePriorityRequest`.

Флаги `titleOverridden` / `descriptionOverridden` остались: они управляют кнопкой
«Сбросить к шаблону».

### Пройденный урок зафиксирован

`state = 'DONE'` теперь запрещает три операции — сервис отвечает `ConflictException`
с кодом `LESSON_LOCKED` (409):

* перестановку, при которой меняется позиция пройденного урока (`PUT /courses/{id}/lessons/order`);
* снятие с занятия (`POST /courses/{id}/lessons/{id}/assign` с `lessonId = null`
  и полная замена состава занятия `PUT /lessons/{id}/topics` без этого урока);
* отвязку от шаблона (`POST /courses/{id}/lessons/{id}/detach`).

Перестановка планируемых уроков, назначение пройденного урока на занятие, правка
контента и сброс переопределения работают как раньше (правка пройденного по-прежнему
запрещена отдельной проверкой `COMPLETED_LESSON_IS_IMMUTABLE`).

### Демо-данные и документация

`db/seed.sql` больше не пишет удалённые колонки; счётчики набора сохранены
(8 учеников, 4 шаблона с 14 уроками и 2 архивными, 10 курсов, 30 уроков курсов,
17 занятий). Обновлены `README.md`, `docs/backend-guide.md`, `docs/course-inheritance.md`.

---

## Этап 3: модель «курс ученика: своя структура, живой контент»

Реализована модель из [course-inheritance.md](course-inheritance.md). Прежние
`study_plans` / `plan_items` / `template_topics` заменены и переименованы,
данные перенесены миграцией.

### Миграция `V6__course_inheritance.sql`

| Что | Было | Стало |
| --- | --- | --- |
| Урок шаблона | `template_topics` | `template_lessons` + `archived`, `content_updated_at` |
| Курс ученика | `study_plans` (`title`) | `student_courses` + `override_title`, `override_description` |
| Урок ученика | `plan_items` (`title`, `completed`) | `student_lessons` + `state`, `override_*`, `snapshot_*`, `last_viewed_at` |
| Скрытые уроки | — | `hidden_template_lessons` |
| Материалы урока | `plan_item_materials` | `student_lesson_materials` |

Контент не хранится в `jsonb`: каждое наследуемое поле — отдельная колонка.
`NULL` = «не переопределено» (наследуется из шаблона), значение = переопределено
(пустая строка — «переопределено пустым»). Пройденный урок получает снимок
контента при переносе, поэтому старые завершённые темы остаются неизменными.

Функция `cancel_lesson_and_reassign` пересоздана под новые имена таблиц и колонку `state`.

### Backend

| Файл | Роль |
| --- | --- |
| `curriculum/domain/LessonContentResolver` | Каскад чтения §4.1: снимок → оверлей → шаблон → default |
| `curriculum/application/StudentCourseService` | Назначение шаблона, правка/сброс оверлея, перемещение, свои уроки, прохождение, скрытие, архивация/отвязка, новые уроки, привязка к занятиям |
| `curriculum/application/CourseTemplateService` | Уроки шаблона, архивация вместо удаления, `content_updated_at` только при правке контента |
| `curriculum/api/StudentCourseController` | REST для курсов и уроков курса |
| `schedule/application/LessonApplicationService` | Читает уроки занятия через `StudentCourseService` |

### Frontend

- «Шаблоны курсов»: уроки шаблона, архивация и возврат, пометки «удалён из шаблона».
- «Ученики»: курсы вместо планов, итоговый контент урока с признаками переопределения,
  «обновлено преподавателем», «удалён из шаблона», сброс к шаблону, прохождение урока,
  отвязка от шаблона, добавление новых уроков шаблона, привязка и спаривание на занятии.
- Модальное окно занятия выбирает уроки курса вместо тем плана.
- Формы правки отправляют только изменённые поля, поэтому оверлей остаётся
  разреженным: правка длительности не замораживает заголовок и описание.
  Очистка описания отправляет `""` — «переопределено пустым».

---

## 1. База данных и миграции Flyway

### Новая миграция `V3`

Добавлен файл [V3__add_student_board_and_plan_metadata.sql](../backend/src/main/resources/db/migration/V3__add_student_board_and_plan_metadata.sql), который приводит схему БД в соответствие с требованиями SRS без поломки существующих таблиц и данных:

| Таблица | Новый столбец | Тип и ограничение | Назначение |
| --- | --- | --- | --- |
| `student_profiles` | `board_url` | `text` | Постоянный URL внешней онлайн-доски ученика (автоматически подставляется в карточки его уроков). |
| `course_templates` | `description` | `text` | Описание мастер-шаблона курса. |
| `study_plans` | `title` | `text NOT NULL DEFAULT 'Учебный план'` | Название конкретного учебного плана (позволяет вести несколько курсов для одного ученика). |

### Обновлённые JPA-сущности и сидер

- [StudentProfile.java](../backend/src/main/java/com/infsys/students/persistence/StudentProfile.java): добавлено поле `boardUrl` и методы доступа.
- [CourseTemplate.java](../backend/src/main/java/com/infsys/curriculum/persistence/CourseTemplate.java): добавлено поле `description` и конструктор с описанием.
- [StudyPlan.java](../backend/src/main/java/com/infsys/curriculum/persistence/StudyPlan.java): добавлено поле `title` (по умолчанию `'Учебный план'`) и 3-аргументный конструктор.
- `DemoDataInitializer` заменён SQL-скриптами `db/reset.sql` и `db/seed.sql` (команды `./run.sh reset|seed|demo`);

### Соблюдение инвариантов `V1` и `V2` на уровне сервисов

- Все операции изменения расписания и изменения привязок тем к урокам сначала берут пессимистичную блокировку строки преподавателя `user_accounts` (`findByIdForUpdate`).
- Для переупорядочивания тем шаблона (`uq_template_topics_order`) и плана (`uq_plan_items_order`), где ограничение уникальности `DEFERRABLE` по умолчанию работает в режиме `IMMEDIATE`, а `CHECK (position >= 0)` запрещает отрицательные значения, применена двухфазная перенумерация через `REORDER_OFFSET = 1_000_000` с промежуточным `saveAllAndFlush`.
- Для замены тем урока (`uq_plan_items_lesson_position`) старые назначения сначала сбрасываются через `saveAllAndFlush`, а затем записываются новые позиции `0` и `1`.

---

## 2. Backend: изменения по модулям

### Модуль `common` — обработка ошибок и исключения

- [ConflictException.java](../backend/src/main/java/com/infsys/common/application/ConflictException.java) — доменное исключение для HTTP `409 Conflict` с машиночитаемым кодом (`SLOT_CONFLICT`, `VERSION_CONFLICT`, `INVALID_STATUS_TRANSITION`, `PLAN_MISMATCH`, `STUDENT_MISMATCH`, `LESSON_TOPICS_FULL`).
- [ResourceNotFoundException.java](../backend/src/main/java/com/infsys/common/application/ResourceNotFoundException.java) — исключение для HTTP `404 Not Found` (отсутствующие или чужие ресурсы).
- [ApiExceptionHandler.java](../backend/src/main/java/com/infsys/common/api/ApiExceptionHandler.java) — единый формат ответа `ErrorResponse(code, message, fieldErrors)`:
  - `400 Bad Request` — `IllegalArgumentException`, ошибки `@Valid` (`VALIDATION_ERROR` с картой полей `fieldErrors`), ошибки параметров запроса/JSON;
  - `404 Not Found` — `ResourceNotFoundException`;
  - `409 Conflict` — `ConflictException`, `IllegalStateException`, `ObjectOptimisticLockingFailureException` (`VERSION_CONFLICT`), а также `DataIntegrityViolationException` и `JpaSystemException` (перехватывает `SQLState P0001` от PL/pgSQL-триггера `check_lesson_overlap` и мапит в `SLOT_CONFLICT` без раскрытия SQL-деталей);
  - `413 Payload Too Large` — `MaxUploadSizeExceededException`.

### Модуль `students` — профили учеников

- [StudentProfileRepository.java](../backend/src/main/java/com/infsys/students/persistence/StudentProfileRepository.java): добавлен пакетный запрос `findByTutorIdAndIdIn`.
- [StudentSummary.java](../backend/src/main/java/com/infsys/students/application/StudentSummary.java): DTO-проекция ученика (`id`, `firstName`, `lastName`, `notes`, `boardUrl`) и метод `displayName()`.
- [StudentService.java](../backend/src/main/java/com/infsys/students/application/StudentService.java):
  - `listForTutor`, `requireOwned`, `findMapByIds`;
  - `createStudent`, `updateStudent`, `deleteStudent` с проверкой существования и принадлежности преподавателю, нормализацией строк и проверкой безопасности `boardUrl` (допускаются только корректные `http://` / `https://` URL).
- [StudentController.java](../backend/src/main/java/com/infsys/students/api/StudentController.java) (`/api/v1/students`):
  - `GET /api/v1/students` — список учеников преподавателя;
  - `GET /api/v1/students/{id}` — карточка ученика;
  - `POST /api/v1/students` — создание (`201 Created`);
  - `PUT /api/v1/students/{id}` — обновление профиля и ссылки на доску;
  - `DELETE /api/v1/students/{id}` — удаление (`204 No Content`).

### Модуль `schedule` — расписание, жизненный цикл урока и окна

- [LessonRepository.java](../backend/src/main/java/com/infsys/schedule/persistence/LessonRepository.java):
  - `findByTutorIdAndIdIn` — пакетная загрузка уроков по ID;
  - `findUpcomingStudentLessons` — активные (`SCHEDULED`, `RESCHEDULED`) предстоящие уроки ученика;
  - `findOverlappingLessons` — поиск пересечений активных уроков с расширенным на буфер окном (`startAt < end + buffer` и `endAt > start - buffer`).
- [ScheduleService.java](../backend/src/main/java/com/infsys/schedule/application/ScheduleService.java): блокировка преподавателя `lockTutor`, валидация интервала, проверка доступности слота `ensureSlotAvailable` (с исключением переносимого урока) и выборка календаря `findCalendarLessons` (лимит диапазона до 31 дня, фильтр `includeCancelled`).
- [LessonSummaryQueryService.java](../backend/src/main/java/com/infsys/schedule/application/LessonSummaryQueryService.java): сервис чтения кратких сведений об уроках (`requireOwned`, `findMapByIds`, `findUpcomingForStudent`) для использования из `curriculum` без образования циклической зависимости между модулями.
- [LessonView.java](../backend/src/main/java/com/infsys/schedule/application/LessonView.java) и [LessonApplicationService.java](../backend/src/main/java/com/infsys/schedule/application/LessonApplicationService.java):
  - `getCalendar`: пакетная загрузка имён, `studentBoardUrl` и привязанных тем для сетки календаря;
  - `createLesson`: создание разового урока (`SCHEDULED`) под блокировкой и с проверкой буфера;
  - `rescheduleLesson`: перенос с проверкой `version` и статуса (`COMPLETED`/`CANCELLED` запрещены), переводом в `RESCHEDULED`, `saveAndFlush` (для возврата актуальной `version`) и сохранением привязанных тем;
  - `cancelLesson`: проверка `version` и статуса (`COMPLETED` запрещён, повторная отмена `CANCELLED` идемпотентна), вызов PL/pgSQL-функции `cancel_lesson_and_reassign` через `LessonCancellation` для каскадного сдвига незавершённых тем;
  - `completeLesson`: перевод `SCHEDULED`/`RESCHEDULED` в `COMPLETED` (отменённые запрещены).
- [LessonController.java](../backend/src/main/java/com/infsys/schedule/api/LessonController.java) (`/api/v1/lessons`):
  - `GET /api/v1/lessons?from=...&to=...&includeCancelled=false`;
  - `POST /api/v1/lessons`;
  - `POST /api/v1/lessons/{id}/reschedule`;
  - `POST /api/v1/lessons/{id}/cancel`;
  - `POST /api/v1/lessons/{id}/complete`.
- [SlotFinderService.java](../backend/src/main/java/com/infsys/schedule/application/SlotFinderService.java) и [SlotController.java](../backend/src/main/java/com/infsys/schedule/api/SlotController.java):
  - добавлен опциональный `excludeLessonId` (чтобы переносимый урок не блокировал сам себя при подборе нового окна);
  - выборка занятых уроков расширена на `[from - buffer, to + buffer]` для корректного учёта буфера на границах диапазона;
  - в `SlotsResponse` добавлено поле `bufferMinutes`.

### Модуль `curriculum` — шаблоны курсов и индивидуальные планы

- [TopicPriority.java](../backend/src/main/java/com/infsys/curriculum/domain/TopicPriority.java): перечисление приоритетов (`HIGH = 1`, `STANDARD = 0`, `OPTIONAL = -1`) с маппингом на целочисленное поле БД.
- [TemplateTopicRepository.java](../backend/src/main/java/com/infsys/curriculum/persistence/TemplateTopicRepository.java) и [PlanItemRepository.java](../backend/src/main/java/com/infsys/curriculum/persistence/PlanItemRepository.java): добавлены пакетные выборки тем по коллекции шаблонов/планов/уроков и точечный поиск по владельцу.
- [LessonTopicSummary.java](../backend/src/main/java/com/infsys/curriculum/application/LessonTopicSummary.java) и [LessonTopicsQueryService.java](../backend/src/main/java/com/infsys/curriculum/application/LessonTopicsQueryService.java): пакетное и одиночное чтение тем, назначенных на уроки.
- [CourseTemplateView.java](../backend/src/main/java/com/infsys/curriculum/application/CourseTemplateView.java), [CourseTemplateService.java](../backend/src/main/java/com/infsys/curriculum/application/CourseTemplateService.java) и [CourseTemplateController.java](../backend/src/main/java/com/infsys/curriculum/api/CourseTemplateController.java) (`/api/v1/templates`):
  - `GET /api/v1/templates`, `GET /api/v1/templates/{id}`, `POST /api/v1/templates`, `PUT /api/v1/templates/{id}`, `DELETE /api/v1/templates/{id}`;
  - `POST /api/v1/templates/{id}/topics`, `PUT /api/v1/templates/{id}/topics/{topicId}`, `DELETE /api/v1/templates/{id}/topics/{topicId}`, `PUT /api/v1/templates/{id}/topics/order`.
- [StudyPlanView.java](../backend/src/main/java/com/infsys/curriculum/application/StudyPlanView.java), [StudyPlanService.java](../backend/src/main/java/com/infsys/curriculum/application/StudyPlanService.java) и [StudyPlanController.java](../backend/src/main/java/com/infsys/curriculum/api/StudyPlanController.java):
  - `GET /api/v1/students/{studentId}/plans` — все планы ученика с темами, привязанными уроками и списком `upcomingLessons`;
  - `POST /api/v1/students/{studentId}/plans` — создание пустого плана или независимой копии мастер-шаблона (`sourceTopicId` сохраняет происхождение темы);
  - `PATCH /api/v1/plans/{planId}`, `DELETE /api/v1/plans/{planId}`;
  - `POST /api/v1/plans/{planId}/items`, `PUT /api/v1/plans/{planId}/items/{itemId}`, `DELETE /api/v1/plans/{planId}/items/{itemId}`, `PUT /api/v1/plans/{planId}/items/order`;
  - `POST /api/v1/plans/{planId}/items/{itemId}/assign` — назначение отдельной темы на урок (или снятие при `lessonId = null` с компактификацией слота);
  - `POST /api/v1/plans/{planId}/items/{itemId}/pair` — объединение темы и следующей за ней темы в спаренный урок (`lesson_position` `0` и `1`);
  - `PUT /api/v1/lessons/{lessonId}/topics` — задание 0, 1 или 2 тем одного плана прямо из карточки урока (только для активных уроков того же ученика).

---

## 3. Frontend: интерфейс, навигация и компоненты

- **Удалён** устаревший демо-экран `frontend/src/pages/SlotFinderPage.jsx` — вместо него реализован полноценный рабочий интерфейс.
- [App.jsx](../frontend/src/App.jsx): маршрутизация `/` (`CalendarPage`), `/students` и `/students/:studentId` (`StudentsPage`), `/templates` (`TemplatesPage`).
- [AppHeader.jsx](../frontend/src/components/AppHeader.jsx): общая шапка с кнопками вкладок («Календарь», «Ученики и планы», «Шаблоны курсов») и динамическим бейджем буфера.
- [client.js](../frontend/src/api/client.js): HTTP-клиент для всех эндпоинтов расписания, учеников, шаблонов и учебных планов; добавлена корректная обработка `204 No Content`, статусов ошибок и `fieldErrors`.
- [dateTime.js](../frontend/src/utils/dateTime.js): конвертация локальной даты/времени в ISO 8601, форматирование интервалов и словари метаданных статусов уроков (`LESSON_STATUS_META`) и приоритетов тем (`TOPIC_PRIORITY_META`).
- [CalendarPage.jsx](../frontend/src/pages/CalendarPage.jsx):
  - объединяет сетку уроков и слой свободных окон на базе FullCalendar (`timeGridWeek`, `timeGridDay`, `interactionPlugin`);
  - цветовое кодирование статусов (`Запланирован`, `Перенесён`, `Проведён`, `Отменён`), вывод назначенных тем в карточках;
  - тумблеры «Показывать свободные окна» и «Показывать отменённые»;
  - создание урока кликом по зелёному окну, по пустой ячейке сетки или кнопкой `+ Занятие`.
- [LessonCreateModal.jsx](../frontend/src/components/LessonCreateModal.jsx): модальное окно создания урока с выбором ученика, даты, времени начала, длительности и обработкой `409` с кнопкой обновления окон.
- [LessonDetailsModal.jsx](../frontend/src/components/LessonDetailsModal.jsx): карточка урока со ссылкой «Открыть доску ученика ↗» (при наличии `studentBoardUrl`), переходом к профилю ученика, настройкой до 2 тем урока прямо из календаря, переносом с подсказкой свободных окон на выбранный день, отметкой «Проведено» и отменой с подтверждением.
- [StudentsPage.jsx](../frontend/src/pages/StudentsPage.jsx): управление списком и профилями учеников, несколькими учебными планами (создание из шаблона или с нуля, переименование, удаление), отметка выполнения тем, приоритеты, смена порядка (`↑`/`↓`), назначение на предстоящие уроки и кнопка «Спарить со следующей».
- [TemplatesPage.jsx](../frontend/src/pages/TemplatesPage.jsx): управление библиотекой мастер-шаблонов курсов и их темами (создание, редактирование, удаление, сортировка `↑`/`↓`).
- [styles.css](../frontend/src/styles.css): добавлены стили кнопок навигации, цветовых бейджей статусов и приоритетов, списков шаблонов/планов и модальных окон.

---

## 4. Автоматические тесты и результаты проверок

### Добавленные тестовые наборы

| Тестовый класс | Тип | Что проверяет |
| --- | --- | --- |
| [SlotFinderServiceTest.java](../backend/src/test/java/com/infsys/schedule/application/SlotFinderServiceTest.java) | Unit (Mockito) | Исключение переносимого урока (`excludeLessonId`), игнорирование `CANCELLED`, учёт буфера на границах диапазона. |
| [LessonApplicationServiceTest.java](../backend/src/test/java/com/infsys/schedule/application/LessonApplicationServiceTest.java) | Unit (Mockito) | Календарь, создание, запрет пересечений с буфером, перенос, идемпотентная отмена, завершение, проверки `version` и принадлежности. |
| [LessonControllerWebTest.java](../backend/src/test/java/com/infsys/schedule/api/LessonControllerWebTest.java) | `@WebMvcTest` | HTTP-статусы `200`/`201`/`400`/`404`/`409`, JSON-валидация и формат `ErrorResponse`. |
| [ScheduleIntegrationTest.java](../backend/src/test/java/com/infsys/schedule/ScheduleIntegrationTest.java) | Integration (PostgreSQL) | Полный цикл урока с Flyway `V1`–`V3`, каскадный сдвиг темы при отмене и перехват триггера `check_lesson_overlap` (`JpaSystemException`). |
| [StudentServiceTest.java](../backend/src/test/java/com/infsys/students/application/StudentServiceTest.java) | Unit (Mockito) | CRUD учеников, нормализация полей, отклонение небезопасных URL (`javascript:...`). |
| [CourseTemplateServiceTest.java](../backend/src/test/java/com/infsys/curriculum/application/CourseTemplateServiceTest.java) | Unit (Mockito) | Создание шаблонов и двухфазная перестановка тем без коллизий позиций. |
| [StudyPlanServiceTest.java](../backend/src/test/java/com/infsys/curriculum/application/StudyPlanServiceTest.java) | Unit (Mockito) | Клонирование шаблона, назначение и спаривание 2 тем, ограничения плана, ученика, лимита в 2 темы и статуса урока. |
| [CurriculumAndStudentWebTest.java](../backend/src/test/java/com/infsys/curriculum/api/CurriculumAndStudentWebTest.java) | `@WebMvcTest` | REST-контракты учеников, шаблонов, планов и назначения тем урока. |
| [CurriculumIntegrationTest.java](../backend/src/test/java/com/infsys/curriculum/CurriculumIntegrationTest.java) | Integration (PostgreSQL) | Проверка `V3` в БД, клонирование шаблона, перестановка с `UNIQUE DEFERRABLE`, спаривание 2 тем и их одновременный каскадный сдвиг при отмене урока. |

### Зафиксированные результаты прогонов

- **Backend (`mvn -B test` с `PERSISTENCE_TEST_DB_URL` против PostgreSQL 16):** 33 из 33 тестов пройдены (`Failures: 0, Errors: 0, Skipped: 0`).
- **Frontend (`npm run build`):** сборка Vite пройдена (`55 modules transformed`).
- **UI в браузере (`http://localhost:5173/`):** проверена работа навигации (`/`, `/students`, `/templates`), отображение демо-данных и отсутствие ошибок в консоли и сети.
