# Backend: карта кода

Гид по текущему состоянию backend: что где лежит, что уже работает, а что пока заготовка.
Если потерялся — начни с раздела [Поток одного запроса](#поток-одного-запроса).

## Что уже работает

Реализован один сценарий целиком — **подбор свободных окон** (Smart Slot Finder, FR-1.3):

```
GET /api/v1/schedule/slots?from=...&to=...&durationMinutes=60
```

Всё остальное (ученики, планы, материалы, доска, аутентификация) — это **слой хранения**:
сущности и репозитории есть, но API-эндпоинтов и сервисов для них пока нет.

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
│   ├── config/SecurityConfig     демо-режим без авторизации
│   └── demo/DemoDataInitializer  наполнение пустой БД
├── identity/                     учётные записи
├── students/                     профили учеников
├── schedule/                     расписание ← здесь рабочая логика
├── curriculum/                   шаблоны курсов и учебные планы
├── materials/                    метаданные файлов
└── workspace/                    сцена доски
```

## Поток одного запроса

Проследим, что происходит при открытии страницы с календарём.

```
1. Браузер            SlotFinderPage.jsx
   FullCalendar сообщает видимую неделю → fetch('/api/v1/schedule/slots?...')

2. Контроллер         SlotController.slots()
   Проверяет durationMinutes > 0, узнаёт tutorId, зовёт сервис

3. Контекст           TutorContext.tutorId()
   В демо — берёт email из app.demo-tutor-email, ищет аккаунт в БД

4. Сервис             SlotFinderService.find()
   Читает buffer_minutes преподавателя
   Читает уроки за период через LessonRepository
   Оставляет только SCHEDULED и RESCHEDULED

5. Алгоритм           SlotFinder.find()
   Чистая функция: рабочий день минус занятые интервалы (с буфером)

6. Ответ              SlotsResponse { slots: [{startAt, endAt, minutes}] }
```

Ничего не пишется в БД — сценарий только на чтение.

## Модуль schedule (главное)

| Файл | Роль |
| --- | --- |
| `api/SlotController.java` | Эндпоинт `GET /slots`. Два `record` внутри — форма JSON. |
| `application/SlotFinder.java` | **Алгоритм.** Без Spring, без БД — легко тестировать. |
| `application/SlotFinderService.java` | Связка «БД → алгоритм». Единственный, кто знает про репозитории. |
| `application/FreeSlot.java` | `record` с парой `Instant` и проверкой в конструкторе. |
| `domain/LessonStatus.java` | `SCHEDULED`, `RESCHEDULED`, `COMPLETED`, `CANCELLED`. |
| `persistence/Lesson.java` | Сущность урока. `@Version` — оптимистичная блокировка. |
| `persistence/LessonRepository.java` | `findCalendarLessons` — уроки, пересекающие период. |
| `persistence/RecurringRule.java` | Правило еженедельного повторения. |
| `persistence/LessonCancellation.java` | Вызов PL/pgSQL-функции отмены через JDBC. |

### Как работает SlotFinder

1. Каждый занятый интервал расширяется на `bufferMinutes` в обе стороны.
2. По каждому дню диапазона берётся окно `08:00–23:00` в нужной зоне.
3. Из окна вычитаются расширенные занятые интервалы.
4. Отбрасываются куски короче требуемой длительности.

Условие пересечения **совпадает** с триггером `check_lesson_overlap` в PostgreSQL.
Поэтому урок, созданный в найденном окне, не получит 409 от базы.

## Слой хранения

13 сущностей, по одной на таблицу из `V1__init_schema.sql`:

| Модуль | Сущности |
| --- | --- |
| `identity` | `UserAccount`, `RefreshSession` |
| `students` | `StudentProfile` |
| `schedule` | `RecurringRule`, `Lesson` |
| `curriculum` | `CourseTemplate`, `TemplateTopic`, `StudyPlan`, `PlanItem` |
| `materials` | `Material`, `LessonMaterial`, `PlanItemMaterial` |
| `workspace` | `BoardScene` |

Особенности маппинга:

- Внешние ключи хранятся **как `long`/`Long`**, без `@ManyToOne`. Нет ленивой загрузки,
  нет N+1, модули не тянут друг друга. Связи явные, через репозитории.
- `@EmbeddedId` в `LessonMaterial` и `PlanItemMaterial` — составные первичные ключи.
- `BoardScene` — `lessonId` служит `@Id`; `jsonb` отображается в `JsonNode`
  через `@JdbcTypeCode(SqlTypes.JSON)`.
- `@Version` у `Lesson` и `BoardScene` — защита от параллельной перезаписи.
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

**`DemoDataInitializer`** — `ApplicationRunner`, срабатывает при старте. Если
`user_accounts` пуста, создаёт преподавателя, двух учеников, шаблон с темами и три урока.
На заполненной БД молча пропускается.

## База данных

| Файл | Что делает |
| --- | --- |
| `db/migration/V1__init_schema.sql` | 13 таблиц, FK, CHECK, UNIQUE, индексы |
| `db/migration/V2__functions_and_triggers.sql` | Триггер пересечений и функция отмены |

**Триггер `check_lesson_overlap`** — не даёт двум активным урокам пересечься
с учётом буфера. Работает на `INSERT` и `UPDATE` полей `tutor_id`, `start_at`, `end_at`, `status`.

**Функция `cancel_lesson_and_reassign`** — отменяет урок и сдвигает его незавершённые темы
на следующие уроки. Блокирует строку преподавателя (`FOR UPDATE`), поэтому операции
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
| `PersistenceTest` | Маппинги, сохранение/чтение, вызов функции отмены | да |

`PersistenceTest` пропускается, если не задана переменная `PERSISTENCE_TEST_DB_URL`.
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
| Новая таблица | миграция `V3__*.sql` + сущность и репозиторий в `persistence/` |
| Новая бизнес-проверка | `application/`, не в контроллере |
| Ошибка → HTTP-код | `ApiExceptionHandler` |
| Настройка | `application.yml` в блок `app:` |

Правило: контроллер не знает про репозитории, репозиторий не знает про HTTP.
Между ними — сервис.

## Что ещё не сделано

- Аутентификация: `SecurityConfig` открыт, `refresh_sessions` пишется, но логики ротации нет.
- API для учеников, планов, материалов, доски — есть только хранение.
- Создание/перенос урока — есть сущность и триггер, нет эндпоинтов.
- Отмена урока — `LessonCancellation` готов, но не подключён к контроллеру.
