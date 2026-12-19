# AGENTS.md

Курсовой проект ИТМО: веб-органайзер репетитора. Модульный монолит:
**backend** — Spring Boot 3.3.5, Java 17, JPA, Flyway, PostgreSQL 16 (`:8080`, `/api/v1`);
**frontend** — React 18 + Vite, чистый JS/JSX (`:5173`, прокси `/api`);
**db** — `reset.sql`, `seed.sql`; PostgreSQL из `docker-compose.yml` (`:5433`, `infsys/infsys/infsys`).

## Запуск и проверки

JDK 17 обязателен (на 21+ падают тесты).

```bash
docker compose up -d
JAVA_HOME=/usr/lib/jvm/java-17-openjdk nohup mvn -f backend/pom.xml spring-boot:run > .run/backend.log 2>&1 &
cd frontend && nohup npm run dev > ../.run/frontend.log 2>&1 &
```

`run.sh` в текущем окружении зависает. Готовность: `curl` на `:8080/api/v1/templates` и `:5173/` → 200.

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk mvn -f backend/pom.xml test
# интеграционные (PersistenceTest, *IntegrationTest, SeedDataTest) без этого молча пропускаются:
PERSISTENCE_TEST_DB_URL=jdbc:postgresql://localhost:5433/infsys_test \
PERSISTENCE_TEST_DB_USERNAME=infsys PERSISTENCE_TEST_DB_PASSWORD=infsys \
JAVA_HOME=/usr/lib/jvm/java-17-openjdk mvn -f backend/pom.xml test
npm --prefix frontend test && npm --prefix frontend run lint && npm --prefix frontend run build
```

Демо-данные (seed — только в пустую базу):

```bash
docker exec -i infsys-postgres psql -U infsys -d infsys < db/reset.sql
docker exec -i infsys-postgres psql -U infsys -d infsys < db/seed.sql
```

## Структура и конвенции

Backend: модули `common, identity, students, schedule, curriculum, preparation, materials`,
в каждом `api / application / domain / persistence`. Контроллер тонкий, `@Transactional` и правила —
в `application`, чистая логика без Spring — в `domain`, сущности и репозитории — в `persistence`.
Внешние ключи хранятся как `long/Long` без `@ManyToOne`; связи через репозитории.
Доступа к чужим данным нет: владение проверяется (`requireOwned…`), id из URL не доверяют.

Frontend: HTTP только через `api/client.js`; иконки из `Icon.jsx` с `aria-label` и `title`; стили —
в `styles.css` (важные правила стережёт `styles.test.js`); без TypeScript и тяжёлых зависимостей.
Перестановка уроков — нативный HTML5 drag&drop, только в режиме «Изменить порядок», за ручку `⠿`,
черновик в состоянии, явные «Сохранить / Сбросить / Отмена», на сервер до сохранения ничего.
Календарь — FullCalendar `timeGrid`, модалки `LessonCreateModal` / `LessonDetailsModal`.
Настенное время в UI — всегда в поясе браузера (FullCalendar без `timeZone`, `utils/dateTime.js`),
поэтому повторяющиеся правила уходят на сервер с `timezone` из `browserTimeZone()`: `localTime`
интерпретируется в том же поясе, в котором пользователь видит календарь. `app.time-zone` — фоллбэк
для запросов без пояса, а не глобальное правило для всего UI.

Тесты фронтенда (vitest + jsdom): раскладки нет — геометрию строк подменяют `getBoundingClientRect`
(`stubRowRects`); `fireEvent.dragOver` теряет `clientY` — drag-события собирают вручную через
`new MouseEvent(type, { clientY })` и `dataTransfer`.

## Схема и API

- Схема — только Flyway `V1…V10`. Применённые миграции не переписывать; изменение — новый `V11__*.sql`.
  `ddl-auto: validate`: сущности и схема должны совпадать (snake_case).
- Пересечения уроков и каскадный сдвиг тем — в БД: триггер `check_lesson_overlap` (SQLSTATE `PZ001`
  → `409 SLOT_CONFLICT`) и функция `cancel_lesson_and_reassign`; не дублировать в Java. Единственное
  исключение — `ScheduleService.ensureSlotAvailable`: его вызывает только генерация повторяющихся серий,
  чтобы поймать конфликт и пропустить занятую дату (ошибку триггера внутри транзакции не поймать —
  PostgreSQL её обрывает). Создание и перенос занятия проверку не вызывают, их отсекает триггер.
- Ошибки: `{code, message, fieldErrors}` из `ApiExceptionHandler`. `ConflictException` даёт 409 с доменным
  кодом; конкурентные правки — через `@Version` урока (`VERSION_CONFLICT`).
- Аутентификации нет: `SecurityConfig` открыт, `TutorContext` берёт демо-преподавателя `demo@example.test`.
  Слой под JWT намеренно оставлен заделом и мёртвым не считается: `identity/persistence/RefreshSession`,
  `RefreshSessionRepository`, таблица `refresh_sessions`, блок `app.auth.*` в `application.yml`.
- Часовой пояс `Europe/Moscow`, рабочий день и буфер — в `application.yml`; параметры переопределяются
  env-переменными (`DB_*`, `APP_*`, `MATERIALS_*`).

## Доменные инварианты

- Структура курса ученика копируется из шаблона **один раз** при назначении; перестановки и новые уроки
  шаблона учеников не трогают.
- Контент: `снимок → оверлей → шаблон → default`. Оверлей разреженный: `NULL` = «не переопределено»,
  `""` = «переопределено пустым»; запись пофайловая (только изменённые поля).
- Пройденный урок (`state = 'DONE'`) неизменяем: контент заморожен снимком; перестановка, снятие
  с занятия и отвязка от шаблона дают `409 LESSON_LOCKED`.
- Перестановка уроков — всегда полным списком id; скрытые в UI уроки сохраняют позиции полного порядка.
- Архивный урок шаблона остаётся у учеников; API отдаёт его всегда, UI скрывает по умолчанию
  (переключатель «Показать удалённые»).
- Материалы крепятся к курсу и уроку курса, не к занятию календаря. У урока ученика дельта
  (скрыть файл шаблона / добавить свой), у курса переопределение набора целиком с кнопкой сброса;
  у пройденного урока список фиксируется снимком. Правки ученика шаблон не меняют.

Удалённые понятия не возвращать: длительность урока шаблона/курса, приоритет урока, `board_url` /
`studentBoardUrl`, `content_updated_at` / `last_viewed_at` / `/view`, `board_scenes`, `/workspace`,
`/board`, `/swap`, привязка материалов к занятиям (`lesson_materials`). Длительность есть только
у занятия в расписании (`lessons`, `recurring_rules`, `/schedule/slots`).

## Definition of done

1. Схема → backend → frontend → тесты доведены до конца; мёртвых полей, DTO, эндпоинтов, CSS и фикстур нет.
2. Схема изменена только новой миграцией, приложение стартует с `ddl-auto: validate`.
3. `mvn test` с `PERSISTENCE_TEST_DB_URL`, `npm test`, `npm run lint`, `npm run build` зелёные.
4. Сценарий проверен на живом приложении, данные возвращены (`db/reset.sql` + `db/seed.sql`).
5. При изменении неочевидных правил или команд обновить `AGENTS.md`.
