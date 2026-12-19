# Backend: карта кода

Гид по текущему состоянию backend: что где лежит, что уже работает, а что пока заготовка.
Если потерялся — начни с раздела [Поток одного запроса](#поток-одного-запроса).

## Что уже работает

Реализованы два этапа целиком — смотри подробный разбор в [changes.md](changes.md).

**Этап 1 — подбор свободных окон** (Smart Slot Finder, FR-1.3):

```
GET /api/v1/schedule/slots?from=...&to=...&durationMinutes=60&excludeLessonId=123
```

**Этап 2 — жизненный цикл урока, ученики, шаблоны курсов, курсы учеников:**

| Группа | Эндпоинты |
| --- | --- |
| Расписание | `GET /lessons`, `POST /lessons` (опц. `courseId`, `fillUpcomingEmpty`), `POST /lessons/{id}/reschedule`, `/cancel`, `/complete`, `PUT /lessons/{id}/topics` |
| Повторяемость | `GET/POST /recurring-rules` (опц. `courseId`), `POST /recurring-rules/batch`, `POST /recurring-rules/{id}/extend`, `DELETE /recurring-rules/{id}?cancelFuture=` |
| Подготовка | `GET /preparation?date=`, `PATCH /preparation/lessons/{lessonId}` |
| Ученики | `GET/POST /students`, `GET/PUT/DELETE /students/{id}` |
| Шаблоны курсов | `GET/POST /templates`, `GET/PUT/DELETE /templates/{id}`, материалы `/templates/{id}/materials/{materialId}`, `/templates/{id}/lessons/{lessonId}/materials/{materialId}`, уроки `/lessons`, `/lessons/order`, `/lessons/{id}/restore` (DELETE урока — архивация) |
| Курсы учеников | `GET/POST /students/{id}/courses`, `PATCH/DELETE /courses/{id}`, `/courses/{id}/reset`, `/courses/{id}/sync-order`, `/courses/{id}/distribute`, материалы `/courses/{id}/materials/{materialId}`, `/courses/{id}/lessons/{lessonId}/materials/{materialId}`, уроки курса `/lessons`, `/lessons/order`, `/lessons/{id}/complete`, `/reset`, `/detach`, `/assign`, `/pair`, `/lessons/from-template` |
| Материалы | `GET/POST /materials`, `GET /materials/{id}/file`, `DELETE /materials/{id}` — библиотека и квота; привязка к курсам и урокам курса — в шаблонах и курсах |

Что пока **не** реализовано: аутентификация (демо-режим с фиксированным преподавателем).

## Структура

Модульный монолит. Каждый модуль в `com.infsys.<модуль>` содержит пакеты:

| Пакет | Что там | Пример |
| --- | --- | --- |
| `api` | REST-контроллеры и DTO | `SlotController` |
| `application` | Сервисы, бизнес-логика | `SlotFinderService`, `SlotFinder` |
| `domain` | Перечисления и доменные типы | `LessonStatus`, `MaterialStatus` |
| `persistence` | JPA-сущности и репозитории | `Lesson`, `LessonRepository` |

```
com.infsys
├── InfsysApplication.java        точка входа
├── common/                       инфраструктура, не предметная область
│   ├── api/ApiExceptionHandler   исключения → HTTP-коды
│   └── config/SecurityConfig     демо-режим без авторизации
├── identity/                     учётные записи
├── students/                     профили учеников
├── schedule/                     расписание ← здесь рабочая логика
├── curriculum/                   шаблоны курсов и курсы учеников
├── materials/                    файлы, квоты и связи «материал — курс/урок»
└── preparation/                  дневной чек-лист подготовки
```

## Поток одного запроса

Проследим, что происходит при открытии страницы с календарём.

```
1. Браузер            CalendarPage.jsx
   FullCalendar сообщает видимую неделю →
   параллельно fetch('/api/v1/lessons?...') и fetch('/api/v1/schedule/slots?...')

2. Контроллер         SlotController.slots()
   Проверяет durationMinutes > 0, узнаёт tutorId, зовёт сервис

3. Контекст           TutorContext.tutorId()
   В демо — берёт email из app.demo-tutor-email, ищет аккаунт в БД

4. Сервис             SlotFinderService.search()
   Читает buffer_minutes преподавателя
   Читает уроки за [from - buffer, to + buffer] через LessonRepository
   Пропускает урок с id = excludeLessonId (переносимый урок не блокирует сам себя)
   Оставляет только SCHEDULED и RESCHEDULED

5. Алгоритм           SlotFinder.find()
   Чистая функция: рабочий день минус занятые интервалы (с буфером)
   «Сейчас» округляется вверх до 5 минут, чтобы окна не начинались с 11:14

6. Ответ              SlotsResponse {
                         tutorId, timeZone, bufferMinutes, durationMinutes,
                         workStart, workEnd, slots: [{startAt, endAt, minutes}]
                       }
```

Занятые уроки фронтенд рисует из ответа `GET /lessons` — отдельного списка `busy`
в ответе слотов нет, чтобы не дублировать данные.

Ничего не пишется в БД — сценарий только на чтение.

## Модуль schedule (главное)

| Файл | Роль |
| --- | --- |
| `api/SlotController.java` | Эндпоинт `GET /slots`. Два `record` внутри — форма JSON. |
| `api/LessonController.java` | `GET/POST /lessons`, перенос, отмена, завершение, темы урока. |
| `application/SlotFinder.java` | **Алгоритм.** Без Spring, без БД — легко тестировать. |
| `application/SlotFinderService.java` | Связка «БД → алгоритм». Единственный, кто знает про репозитории. |
| `application/ScheduleService.java` | Блокировка преподавателя, проверка доступности слота. |
| `application/LessonApplicationService.java` | Жизненный цикл урока: создание, перенос, отмена, завершение. |
| `application/LessonSummaryQueryService.java` | Краткие сведения об уроках для модуля `curriculum`. |
| `application/FreeSlot.java` | `record` с парой `Instant` и проверкой в конструкторе. |
| `domain/LessonStatus.java` | `SCHEDULED`, `RESCHEDULED`, `COMPLETED`, `CANCELLED`. |
| `persistence/Lesson.java` | Сущность урока. `@Version` — оптимистичная блокировка. |
| `persistence/LessonRepository.java` | `findCalendarLessons` — уроки, пересекающие период. |
| `persistence/RecurringRule.java` | Правило еженедельного повторения. |
| `persistence/LessonCancellation.java` | Вызов PL/pgSQL-функции отмены через JDBC. |

### Как работает SlotFinder

1. Каждый занятый интервал расширяется на `bufferMinutes` в обе стороны.
2. По каждому дню диапазона берётся окно `app.work-day-start`–`app.work-day-end`
   (по умолчанию `08:00–23:00`) в зоне `app.time-zone`.
3. Из окна вычитаются расширенные занятые интервалы.
4. Отбрасываются куски короче требуемой длительности.
5. Начало поиска — «сейчас», округлённое вверх до 5 минут.

Условие пересечения **совпадает** с триггером `check_lesson_overlap` в PostgreSQL.
Поэтому урок, созданный в найденном окне, не получит 409 от базы.

## Слой хранения

13 сущностей, по одной на таблицу из `V1__init_schema.sql`:

| Модуль | Сущности |
| --- | --- |
| `identity` | `UserAccount`, `RefreshSession` |
| `students` | `StudentProfile` |
| `schedule` | `RecurringRule`, `Lesson` |
| `curriculum` | `CourseTemplate`, `TemplateLesson`, `StudentCourse`, `StudentLesson`, `HiddenTemplateLesson` |
| `materials` | `Material`, `StudentLessonMaterial`, `StudentLessonHiddenMaterial`, `StudentLessonMaterialSnapshot`, `TemplateCourseMaterial`, `TemplateLessonMaterial`, `StudentCourseMaterial` |

Особенности маппинга:

- Внешние ключи хранятся **как `long`/`Long`**, без `@ManyToOne`. Нет ленивой загрузки,
  нет N+1, модули не тянут друг друга. Связи явные, через репозитории.
- `@EmbeddedId` в таблицах связей материалов — составные первичные ключи.
- `@Version` у `Lesson` — защита от параллельной перезаписи.
- `@CreationTimestamp` у `Material` и `RefreshSession` — `created_at` заполняет Hibernate.

`ddl-auto: validate` — Hibernate **не создаёт** таблицы, а сверяет маппинги со схемой
и падает при расхождении. Схему меняем только миграциями Flyway.

## Инфраструктура

**`SecurityConfig`** — отключает CSRF и разрешает всё. Это демо-заглушка: без неё Spring
Security закрыл бы API сгенерированным паролем. При включении JWT это удаляется.

**`TutorContext`** — «кто сейчас работает». В демо возвращает аккаунт по email из конфига.
Когда появится аутентификация, возьмёт email из `SecurityContext`, остальной код не изменится.

**`ApiExceptionHandler`** — `IllegalArgumentException` → 400, `IllegalStateException` → 409,
тело `{"message": "..."}`. Фронтенд показывает этот текст пользователю.

**Автонаполнения при старте больше нет.** Данные для демонстрации лежат в
`db/seed.sql` и применяются явно: `./run.sh demo` (очистка + наполнение).
Backend на старте ничего не создаёт, поэтому повторный запуск не дублирует строк.

## База данных

| Файл | Что делает |
| --- | --- |
| `db/migration/V1__init_schema.sql` | 13 таблиц, FK, CHECK, UNIQUE, индексы |
| `db/migration/V2__functions_and_triggers.sql` | Триггер пересечений и функция отмены |
| `db/migration/V3__add_student_board_and_plan_metadata.sql` | `student_profiles.board_url`, `course_templates.description`, `study_plans.title` |
| `db/migration/V4__lesson_overlap_sqlstate.sql` | Отдельный SQLSTATE `PZ001` для конфликта слотов |
| `db/migration/V5__compact_cancelled_lesson_topics.sql` | Плотные `lesson_position` при переносе тем |
| `db/migration/V6__course_inheritance.sql` | Модель «своя структура, живой контент»: `template_lessons`, `student_courses`, `student_lessons`, `hidden_template_lessons` |
| `db/migration/V7__drop_lesson_duration_priority_and_board_url.sql` | Убирает из урока шаблона и курса длительность, приоритет, бейдж «обновлено преподавателем» и ссылку на внешнюю доску ученика |
| `db/migration/V8__flexible_recurrence_and_cross_course_lessons.sql` | Гибкое повторение (`recurrence_type`, `interval_value`, `days_of_week`), кросс-курсовые занятия |
| `db/migration/V9__recurring_rule_course.sql` | Привязка правила повторения к курсу |
| `db/migration/V10__course_materials.sql` | Дроп доски и привязок материалов к занятиям; материалы курса и урока с дельтами и снимком |
| `db/reset.sql` | Очистка всех таблиц с `RESTART IDENTITY` (кроме `flyway_schema_history`) |
| `db/seed.sql` | Демо-набор: 8 учеников, 4 шаблона с 14 уроками, 10 курсов, 17 занятий; только в пустую базу |

**Модель курса ученика** — `docs/course-inheritance.md`. Коротко: структура копируется один раз
(уроки курса — ссылки на уроки шаблона), контент читается из шаблона с наложением разреженного
оверлея ученика, прохождение замораживает контент снимком. Оверлей и снимок — обычные
native-колонки (`override_*`, `snapshot_*`), `NULL` означает «не переопределено».

Каскад чтения живёт в доменном классе `curriculum/domain/LessonContentResolver`:
`снимок → оверлей → шаблон → default`. Запись — в `curriculum/application/StudentCourseService`.

**Запись в оверлей пофайловая** (§4.3): `PUT /courses/{id}/lessons/{lessonId}` и
`PATCH /courses/{id}` принимают только изменённые поля. `null`/отсутствие поля —
«не трогаем, продолжает наследоваться»; `""` — «переопределено пустым».
Поэтому правка заголовка не замораживает описание.

`DELETE /templates/{id}` не падает у шаблона с назначенными курсами: перед удалением
итоговый контент материализуется в оверлеи курсов и запланированных уроков
(пройденные уроки уже заморожены снимком). Свой курс (без шаблона) правится и
переименовывается как обычно; сброс к шаблону для него запрещён — наследовать неоткуда.

**Материалы** крепятся к курсу и уроку курса (шаблон и курс ученика). У урока ученика —
дельта: видны файлы урока шаблона, их можно скрыть (`student_lesson_hidden_materials`) и добавить
свои (`student_lesson_materials`). У курса — переопределение набора целиком
(`student_courses.override_materials`): первая правка материализует набор шаблона, сброс
(`POST /courses/{id}/reset`) возвращает наследование. Пройденный урок фиксирует итоговый список
снимком (`student_lesson_material_snapshot`). Логика — `curriculum/application/CourseMaterialService`.

**Пройденный урок зафиксирован** (§6.4): `StudentCourseService` бросает `ConflictException`
с кодом `LESSON_LOCKED` (409), если у урока `state = 'DONE'` пытаются изменить позицию
(`PUT /courses/{id}/lessons/order`), снять его с занятия (`/assign` с `lessonId = null`
или полная замена состава занятия `PUT /lessons/{id}/topics` без этого урока)
или отвязать от шаблона (`/detach`). Перестановка разрешена, пока ни один пройденный
урок не меняет свою позицию: планируемые уроки переставляются как раньше.

**Триггер `check_lesson_overlap`** — не даёт двум активным урокам пересечься
с учётом буфера. Работает на `INSERT` и `UPDATE` полей `tutor_id`, `start_at`, `end_at`, `status`.

**Функция `cancel_lesson_and_reassign`** — отменяет урок и сдвигает его незавершённые уроки курса
на следующие занятия (V6 пересоздаёт её под новые имена таблиц). Блокирует строку преподавателя (`FOR UPDATE`), поэтому операции
одного преподавателя сериализуются. Повторная отмена ничего не ломает.

## Конфигурация

`application.yml`:

| Параметр | Значение по умолчанию | Зачем |
| --- | --- | --- |
| `spring.datasource.url` | `jdbc:postgresql://localhost:5433/infsys` | Docker-compose поднимает Postgres на 5433 |
| `spring.jpa.hibernate.ddl-auto` | `validate` | Схему создаёт Flyway, не Hibernate |
| `app.demo-tutor-email` | `demo@example.test` | От чьего имени работает демо |
| `app.time-zone` | `Europe/Moscow` | Зона для расчёта окон |
| `app.work-day-start/end` | `08:00` / `23:00` | Границы рабочего дня |

Все параметры можно переопределить env-переменными: `DB_URL`, `DB_USERNAME`,
`DB_PASSWORD`, `DEMO_TUTOR_EMAIL`, `APP_TIME_ZONE`, `APP_WORK_DAY_START`, `APP_WORK_DAY_END`.

## Тесты

| Файл | Что проверяет | Нужна БД |
| --- | --- | --- |
| `SlotFinderTest` | 6 тестов алгоритма: пустой день, разрез урока, граница буфера, границы дня, плохие параметры | нет |
| `SlotFinderServiceTest` | `excludeLessonId`, отменённые уроки, расширение диапазона на буфер | нет |
| `LessonApplicationServiceTest` | Создание/перенос/отмена/завершение урока, конфликты версий | нет |
| `StudentServiceTest` | CRUD учеников, нормализация полей, проверка владельца | нет |
| `CourseTemplateServiceTest` | Шаблоны, уроки шаблона, архивация, переупорядочивание | нет |
| `LessonControllerWebTest`, `CurriculumAndStudentWebTest` | HTTP-контракты и коды ошибок | нет |
| `PersistenceTest` | Маппинги, сохранение/чтение, вызов функции отмены | да |
| `ScheduleIntegrationTest`, `CurriculumIntegrationTest` | Сквозные сценарии с реальной схемой; наследование по каждому полю, оверлеи (включая «переопределено пустым»), снимки, скрытие и отвязка уроков, запреты для пройденных уроков (`LESSON_LOCKED`) | да |
| `CourseInheritanceMigrationTest` | Перенос существующих данных миграцией V6: свой `description` при совпавшем заголовке сохраняется, фиктивных переопределений нет | да |

`PersistenceTest` и `*IntegrationTest` пропускаются, если не задана переменная `PERSISTENCE_TEST_DB_URL`.
Запуск на отдельной базе:

```bash
PERSISTENCE_TEST_DB_URL=jdbc:postgresql://localhost:55432/postgres \
PERSISTENCE_TEST_DB_USERNAME=infsys \
mvn -f backend/pom.xml test
```

## Запуск

```bash
./run.sh            # Postgres + backend + frontend
./run.sh status     # что запущено
./run.sh logs       # хвост логов
./run.sh stop       # остановить
```

Вручную: `docker compose up -d postgres`, затем `mvn -f backend/pom.xml spring-boot:run`.

## Куда что добавлять

| Задача | Куда идти |
| --- | --- |
| Новый эндпоинт | `api/` нужного модуля + метод в сервисе `application/` |
| Новая таблица | миграция `V4__*.sql` + сущность и репозиторий в `persistence/` |
| Новая бизнес-проверка | `application/`, не в контроллере |
| Ошибка → HTTP-код | `ApiExceptionHandler` (`ConflictException` → 409, `ResourceNotFoundException` → 404) |
| Настройка | `application.yml` в блок `app:` |

Правило: контроллер не знает про репозитории, репозиторий не знает про HTTP.
Между ними — сервис.

## Что ещё не сделано

- Аутентификация: `SecurityConfig` открыт, `refresh_sessions` предусмотрена в схеме, но JWT-ротация пока не включена (демо-режим).
