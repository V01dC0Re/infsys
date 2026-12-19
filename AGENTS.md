# AGENTS.md

Правила работы с репозиторием для агентов и людей. Читать перед изменениями кода.

## О проекте

Курсовой проект ИТМО: веб-органайзер репетитора — календарь занятий, курсы учеников,
шаблоны курсов, подготовка к уроку, материалы. Модульный монолит:

- **backend** — Spring Boot 3.3.5, Java 17, JPA/Hibernate, Flyway, PostgreSQL 16, порт `8080`, префикс API `/api/v1`;
- **frontend** — React 18 + Vite, чистый JS/JSX без TypeScript, порт `5173`, прокси `/api` → backend;
- **db** — `reset.sql` и `seed.sql` для демо-данных;
- **docs** — Markdown-описания и LaTeX-документация (`concept`, `srs`, `architecture`).

Аутентификации пока нет: `SecurityConfig` открывает API, `TutorContext` берёт демо-преподавателя
`demo@example.test` (см. `app.demo-tutor-email`). Часовой пояс — `Europe/Moscow`,
рабочий день и буфер настраиваются в `backend/src/main/resources/application.yml`.

## Запуск

PostgreSQL — контейнер из `docker-compose.yml` (порт **5433** → 5432, БД/пользователь/пароль `infsys`):

```bash
docker compose up -d
```

Backend и frontend — обычными командами. `run.sh` умеет `start|stop|status|logs|restart|reset|seed|demo`,
но в текущем окружении он **зависает**, поэтому сервисы удобнее поднимать напрямую:

```bash
# backend (нужен JDK 17)
JAVA_HOME=/usr/lib/jvm/java-17-openjdk nohup mvn -f backend/pom.xml spring-boot:run > .run/backend.log 2>&1 &

# frontend
cd frontend && nohup npm run dev > ../.run/frontend.log 2>&1 &
```

Проверка готовности: `curl -s -o /dev/null -w '%{http_code}' http://localhost:8080/api/v1/templates`
и `http://localhost:5173/` → `200`. Логи — в `.run/` (каталог в `.gitignore`).

**JDK 17 обязателен** (проект собран под него; на 21+ падают тесты). Проверка: `java -version`.

## Проверки (обязательны перед коммитом)

```bash
# backend: юнит- и web-тесты; интеграционные пропускаются без БД
JAVA_HOME=/usr/lib/jvm/java-17-openjdk mvn -f backend/pom.xml test

# backend полностью, с реальной схемой в отдельной базе
docker exec infsys-postgres psql -U infsys -d postgres -c "CREATE DATABASE infsys_test OWNER infsys;"
PERSISTENCE_TEST_DB_URL=jdbc:postgresql://localhost:5433/infsys_test \
PERSISTENCE_TEST_DB_USERNAME=infsys PERSISTENCE_TEST_DB_PASSWORD=infsys \
JAVA_HOME=/usr/lib/jvm/java-17-openjdk mvn -f backend/pom.xml test

# frontend
npm --prefix frontend test      # vitest, jsdom
npm --prefix frontend run lint  # eslint, конфиг .eslintrc.cjs
npm --prefix frontend run build
```

Интеграционные тесты (`PersistenceTest`, `*IntegrationTest`, `SeedDataTest`) без
`PERSISTENCE_TEST_DB_URL` молча пропускаются — не считайте их «зелёными» вслепую.

## Структура и куда что добавлять

Backend, каждый бизнес-модуль повторяет четыре пакета:

```
backend/src/main/java/com/infsys/
├── common/        api/ApiExceptionHandler, config/SecurityConfig, исключения
├── identity/      учётные записи (TutorContext, TutorLock)
├── students/      профили учеников
├── schedule/      расписания, слоты, занятия  ← основная логика
├── curriculum/    шаблоны курсов и курсы учеников
├── preparation/   дневной чек-лист подготовки
└── materials/     файлы, квоты и связи «материал — курс/урок»
     └── <module>/{api,application,domain,persistence}
```

- контроллер — тонкий, только DTO и вызов сервиса;
- бизнес-правила и `@Transactional` — в `application`;
- доменные вычисления без Spring — в `domain`;
- JPA-сущности и репозитории — в `persistence`;
- тесты: `backend/src/test/java/com/infsys/...`, мок-тесты рядом с модулем, интеграционные — в корне модуля.

Frontend:

```
frontend/src/
├── api/client.js        единственная точка HTTP-запросов (fetch + разбор ошибок)
├── components/          AppHeader, модалки занятия, Icon (инлайновые SVG), LessonMaterials
├── hooks/useLessonReorder.js  режим изменения порядка уроков
├── pages/               CalendarPage, StudentsPage, TemplatesPage (+ тесты рядом)
├── utils/               dateTime, lessonOrder (+ юнит-тесты)
├── styles.css           все стили одним файлом (styles.test.js стережёт важные правила)
└── test/setup.js
```

## База данных и миграции

- Схема — только Flyway: `backend/src/main/resources/db/migration/V1…V10`. **Применённые миграции не переписываем**;
  изменение схемы — новый файл `V11__…sql`, который дропает/добавляет колонки вместе с зависимыми ограничениями.
- `spring.jpa.hibernate.ddl-auto: validate`: сущность и схема должны совпадать точно (имена колонок — snake_case
  от camelCase полей), иначе приложение не стартует.
- Данные: `db/reset.sql` чистит таблицы (`RESTART IDENTITY`, `flyway_schema_history` не трогает),
  `db/seed.sql` наполняет **только пустую** базу и падает с сообщением, если данные уже есть:

```bash
docker exec -i infsys-postgres psql -U infsys -d infsys < db/reset.sql
docker exec -i infsys-postgres psql -U infsys -d infsys < db/seed.sql
```

- В схеме уже есть триггеры и функции: `check_lesson_overlap` (SQLSTATE `PZ001`) и `cancel_lesson_and_reassign`.
  Пересечения занятий и каскадный сдвиг тем делаются на уровне БД, не дублируйте это в Java.

## API и ошибки

- Все ответы — `/api/v1/...`, DTO — `record`-ы в `api`-пакете модуля.
- Ошибки — единый формат `{ "code", "message", "fieldErrors" }` из `ApiExceptionHandler`.
  Коды: `BAD_REQUEST`, `VALIDATION_ERROR`, `NOT_FOUND`, `CONFLICT`, `VERSION_CONFLICT`,
  `SLOT_CONFLICT`, `PAYLOAD_TOO_LARGE`, доменные (`LESSON_LOCKED`, `INVALID_STATUS_TRANSITION` и т.п.),
  которые бросаются как `ConflictException(code, message)`.
- Конкурентные правки — через `version` занятия и `ObjectOptimisticLockingFailureException`.
- Все запросы — от лица одного преподавателя; владение проверяется (`requireOwned…`), не полагайтесь на id из URL.

## Доменные инварианты — не ломать

Модель курса ученика описана в `docs/course-inheritance.md`:

- структура копируется из шаблона **один раз** при назначении; перестановки и новые уроки шаблона учеников не трогают;
- контент наследуется до прохождения: снимок → оверлей → шаблон → значение по умолчанию;
- оверлей разреженный: `NULL` = «не переопределено», `""` = «переопределено пустым», правка идёт пофайлово;
- пройденный урок (`state = 'DONE'`) неизменяем: контент заморожен снимком, перестановка, снятие с занятия
  и отвязка от шаблона дают `409 LESSON_LOCKED`;
- архивный урок шаблона (`archived`) остаётся у учеников; в UI такие уроки скрыты по умолчанию
  (переключатель «Показать удалённые»), но API отдаёт их всегда;
- перестановка уроков всегда идёт **полным списком id**; скрытые в UI уроки остаются на своих индексах
  полного порядка (иначе позиции разъедутся);
- в курсе ученика пройденные уроки — фиксированные разделители: их нельзя перетаскивать и нельзя
  «перепрыгивать» при вставке;
- материалы крепятся к курсу и уроку курса (шаблон и курс ученика), а не к занятию календаря:
  у урока ученика — дельта (можно скрыть отдельный файл шаблона и добавить свой), у курса —
  переопределение набора целиком (кнопка сброса возвращает наследование), у пройденного урока
  список фиксируется снимком; правки ученика шаблон не меняют.

Удалённые понятия **не возвращать**: длительность урока шаблона/курса, приоритет урока
(`Базовый/Высокий/Факультативный`), ссылка на внешнюю доску ученика (`board_url`, `studentBoardUrl`),
инфраструктура бейджа «обновлено преподавателем» (`content_updated_at`, `last_viewed_at`, `/view`),
доска и «рабочее место урока» (`board_scenes`, `/lessons/{id}/workspace`, `/board`, `/swap`),
привязка материалов к занятиям календаря (`lesson_materials`).
Длительность осталась только у занятия в расписании (`lessons`, `recurring_rules`, `/schedule/slots`).

## Frontend: конвенции

- Чистый JS + JSX, без TypeScript и без новых тяжёлых зависимостей.
- HTTP — только через `api/client.js`; компоненты не вызывают `fetch` напрямую.
- Очевидные действия — иконки из `components/Icon.jsx` с обязательными `aria-label` и `title`;
  текстовые кнопки оставляем там, где смысл неочевиден.
- Стили — в `frontend/src/styles.css`; правила, от которых зависит поведение (перенос текста в модалке,
  линия/щель вставки, отсутствие удалённых классов), стережёт `styles.test.js`.
- Перестановка уроков: нативный HTML5 drag&drop, только в режиме «Изменить порядок», только за ручку `⠿`,
  черновик в состоянии и явные «Сохранить / Сбросить / Отмена» (`hooks/useLessonReorder.js`).
  На сервер ничего не уходит до «Сохранить».
- Календарь — FullCalendar (`timeGrid`), модалки — `LessonCreateModal` и `LessonDetailsModal`.

Тесты фронтенда (`vitest` + `jsdom`) учитывают две ловушки:

- jsdom не считает раскладку — геометрию строк подменяют `getBoundingClientRect`
  (`stubRowRects` в тестах страниц);
- `fireEvent.dragOver` не переносит `clientY`, поэтому drag-события собирают вручную:
  `new MouseEvent(type, { clientY })` + `Object.defineProperty(event, 'dataTransfer', …)`.

## Документация

- `README.md` — обзор, запуск, тесты, демо-данные.
- `docs/backend-guide.md` — карта backend: модули, поток запроса, слой хранения, тесты, «куда что добавлять».
- `docs/course-inheritance.md` — модель наследования контента (источник истины по курсам ученика).
- `docs/changes.md` — журнал этапов: новый этап добавляем **новым разделом сверху**, историю не переписываем.
- `docs/*.tex` — `concept`, `srs`, `architecture`. Меняете поведение — правьте и `.tex`;
  сборка: `cd docs && latexmk -pdf -interaction=nonstopmode concept.tex` (так же `srs`, `architecture`).
  PDF в репозиторий не коммитятся (`*.pdf` в `.gitignore`).

## Гигиена репозитория

Уже в `.gitignore`: `backend/target/`, `frontend/node_modules/`, `frontend/dist/`, `.run/`, `.pi/`, PDF и
LaTeX-побочные файлы. Не коммитить `node_modules`, `dist`, логи и состояние агента.

`.pi/` — служебный каталог агента (цели, локальные скрипты); он в `.gitignore`, поэтому проектные
инструкции и скрипты, которые должны попасть в репозиторий, кладём в обычные каталоги (`docs/`,
`.agents/skills/`, корень).

## Definition of done

1. Изменения сделаны «до конца»: схема → backend → frontend → тесты → документация. Мёртвых полей,
   DTO, эндпоинтов, CSS-классов и фикстур не остаётся.
2. Схема изменена только новой миграцией; сущности совпадают со схемой (приложение стартует).
3. `mvn test` (с `PERSISTENCE_TEST_DB_URL`), `npm test`, `npm run lint`, `npm run build` — зелёные.
4. Проверено на живом приложении: сценарий из задачи работает, данные после проверки возвращены
   в исходное состояние (`db/reset.sql` + `db/seed.sql` при необходимости).
5. Обновлены `README.md` / `docs/*.md` / `docs/*.tex` там, где поменялось поведение; этап отражён в `docs/changes.md`.