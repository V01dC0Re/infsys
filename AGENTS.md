# AGENTS.md

Курсовой проект ИТМО: веб-органайзер репетитора. Модульный монолит:
**backend** — Spring Boot 3.3.5, Java 17, JPA, Flyway, PostgreSQL 16 (`:8080`, `/api/v1`);
**frontend** — React 18 + Vite, чистый JS/JSX (`:5173`, прокси `/api` и `/mcp`);
**db** — `reset.sql`, `seed.sql`; PostgreSQL из `docker-compose.yml` (`:5433`, `infsys/infsys/infsys`).

## Запуск и проверки

JDK 17 обязателен (на 21+ падают тесты).

```bash
docker compose up -d
JAVA_HOME=/usr/lib/jvm/java-17-openjdk nohup mvn -f backend/pom.xml spring-boot:run > .run/backend.log 2>&1 &
cd frontend && nohup npm run dev > ../.run/frontend.log 2>&1 &
```

`run.sh` в текущем окружении зависает. Готовность: `curl` на `:8080/api/v1/templates` без сессии → 401, на `:5173/` → 200.

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk mvn -f backend/pom.xml test
# интеграционные (PersistenceTest, *IntegrationTest, SeedDataTest) без этого молча пропускаются:
PERSISTENCE_TEST_DB_URL=jdbc:postgresql://localhost:5433/infsys_test \
PERSISTENCE_TEST_DB_USERNAME=infsys PERSISTENCE_TEST_DB_PASSWORD=infsys \
JAVA_HOME=/usr/lib/jvm/java-17-openjdk mvn -f backend/pom.xml test
npm --prefix frontend test && npm --prefix frontend run lint && npm --prefix frontend run build
```

Демо-данные (seed — только в пустую базу). После SQL-наполнения установите файлы;
`./run.sh seed-files` восстанавливает их и в ранее наполненной базе, без сброса и перезаписи файлов.
Если backend использует `MATERIALS_STORAGE_DIR`, передайте то же значение скрипту.

```bash
docker exec -i infsys-postgres psql -U infsys -d infsys < db/reset.sql
docker exec -i infsys-postgres psql -U infsys -d infsys < db/seed.sql
./run.sh seed-files
```

## Структура и конвенции

Backend: модули `common, identity, students, schedule, curriculum, preparation, materials, mcp, assistant`,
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

- Схема — только Flyway `V1…V13`. Применённые миграции не переписывать; изменение — новый `V14__*.sql`.
  `ddl-auto: validate`: сущности и схема должны совпадать (snake_case).
- Пересечения уроков и каскадный сдвиг тем — в БД: триггер `check_lesson_overlap` (SQLSTATE `PZ001`
  → `409 SLOT_CONFLICT`) и функция `cancel_lesson_and_reassign`; не дублировать в Java. Единственное
  исключение — `ScheduleService.ensureSlotAvailable`: его вызывает только генерация повторяющихся серий,
  чтобы поймать конфликт и пропустить занятую дату (ошибку триггера внутри транзакции не поймать —
  PostgreSQL её обрывает). Создание и перенос занятия проверку не вызывают, их отсекает триггер.
  В «Подборе окон» `GET /api/v1/schedule/slots?bufferMinutes=…` может увеличить паузу только для
  поиска: эффективная пауза — максимум из запроса и обязательного буфера репетитора.
- Ошибки: `{code, message, fieldErrors}` из `ApiExceptionHandler`; перевод исключений в код и сообщение
  живёт в `common/application/ApiErrors` и общий для REST и MCP. `ConflictException` даёт 409 с доменным
  кодом; конкурентные правки — через `@Version` урока (`VERSION_CONFLICT`).
- Аутентификация репетиторов включена (`SecurityConfig`, `JwtAuthenticationFilter`): `/api/v1/**`
  требует JWT (`Authorization: Bearer` или `HttpOnly` cookie `infsys_access` / `infsys_refresh`),
  кроме `/api/v1/auth/{register,login,refresh,logout}` и публичного портала учеников `/api/v1/portal/**`.
  Кабинет ученика открывается по `/s/:token`: одна ссылка даёт доступ только к расписанию, курсам и
  видимым материалам одного профиля. API `/api/v1/portal/{shareToken}` проверяет актуальность ссылки
  на каждом запросе, включая файлы. V13 удаляет прежние общие кабинеты, но сохраняет исходные ссылки.
  Демо-учётка из `seed.sql`: `demo@example.test` / `demo` (`{noop}demo`).
  Исключение — MCP-эндпоинт `/mcp`: у него собственная bearer-авторизация по токенам `mcp_tokens`,
  не зависящая от браузера (см. раздел «MCP-сервер»).
- Часовой пояс `Europe/Moscow`, рабочий день и буфер — в `application.yml`; параметры переопределяются
  env-переменными (`DB_*`, `APP_*`, `MATERIALS_*`).

## MCP-сервер

- Эндпоинт `/mcp` — Streamable HTTP на официальном MCP Java SDK 2.2.1 (`mcp-core` + `mcp-json-jackson2`).
  Spring AI не подключать: актуальная ветка требует Spring Boot 4, а проект на 3.3.5 / Java 17.
  Транспорт и сборка сервера — в `mcp/api/McpServerConfig` (сервлет + фильтр на `/mcp`).
- Авторизация независима от браузера: только `Authorization: Bearer mcp_…` (страница `/settings/mcp` и
  `GET/POST/PATCH/DELETE /api/v1/mcp/tokens*` при этом ходят под обычной JWT-сессией репетитора). Открытый токен показывается
  один раз, в `mcp_tokens` лежит SHA-256 хеш и префикс для списка. Токен бессрочный; отзыв — `revoked`
  через `PATCH /api/v1/mcp/tokens/{id}`, проверка выполняется на каждом запросе. Владелец токена и набор
  его прав кладутся в `McpTransportContext` запроса; на `SecurityContext`/`TutorContext` внутри обработчика
  инструмента не полагаться (поток может быть не тот).
- Инструменты — тонкие адаптеры над application-сервисами в `mcp/application/McpToolCatalog`: новый
  инструмент описывается там же (имя, русские title/description, JSON Schema, группа `READ`/`WRITE`/`DANGEROUS`,
  Jakarta-валидация аргументов) и автоматически появляется в `GET /api/v1/mcp/tools` для страницы `/settings/mcp`.
  Доменные правила (владение, пересечения, версии, заморозка `DONE`) не дублировать.
- MCP публикует 30 инструментов. Однотипные действия объединены в `McpGroupedTools`:
  например, `attach_material` принимает `{"operation":{"action":"course_lesson","courseId":1,"lessonId":2,"materialId":3}}`.
  Права в `mcp_tokens.allowed_tools` по-прежнему хранятся под прежними именами отдельных действий;
  `tools/list` показывает группу, если разрешено хотя бы одно действие, а `tools/call` возвращает
  `TOOL_NOT_ENABLED` при попытке другого действия. В `GET /api/v1/mcp/tools` поле `name` — ID права,
  `toolName` и `action` — имя и подкоманда MCP. Разрешения сохраняются, но клиенты должны обновить
  список инструментов и использовать новый формат вызова.
  Инструменты изменения существующего занятия (включая `assign_lesson_topics`) принимают актуальную
  `version`; ошибки возвращаются JSON-текстом `{code, message, fieldErrors}` через `ApiErrors`.
  `find_free_slots` поддерживает дополнительную паузу, как REST. Повторы можно создавать по одному
  или пакетом, продлевать и удалять с явным `cancelFuture`. Создание/редактирование ученика не
  возвращает секрет ссылки. Новые инструменты не добавляются в уже выданные токены автоматически.
- Инструменты правки шаблонов/курсов и файлов вызывают те же сервисы, что и REST. Бинарные данные в MCP
  передаются стандартным Base64 (до 4 МиБ на файл); большие файлы — через веб-интерфейс. Сервер MCP
  не читает файлы клиента по пути и не скачивает их по URL.
- Ученические ссылки доступны через `get_student_share_link` и `change_student_share_link` (`generate` /
  `revoke`). Путь `/s/…` даёт доступ без входа; выдавать право чтения ссылки только
  доверенным клиентам. Выдача заменяет старую ссылку, отзыв прекращает доступ к кабинету и файлам.
- UI: страница `/settings/mcp` («MCP») — создание/редактирование/отзыв/удаление токенов, три независимые
  группы «Чтение» (по умолчанию), «Запись» и «Опасные действия», одноразовый показ токена и сниппет.
  В `DANGEROUS` входят удаление, сброс правок, архивирование, отвязка урока от шаблона, отмена/завершение
  занятий и просмотр/выдача/отзыв ссылок кабинетов. Переключатели меняют набор действий по каталогу;
  частичные права старого токена показываются отдельно и не расширяются без явного включения группы.
  `GET /api/v1/mcp/tokens` секреты не отдаёт. Сниппет использует origin открытой страницы.
  При развёртывании на одном публичном адресе направляйте `/api/**` и `/mcp` на backend,
  а `/settings/mcp` и другие маршруты React — на frontend с fallback на `index.html`.

## Встроенный чат-помощник

- Эндпоинты `GET /api/v1/assistant/tools` и `POST /api/v1/assistant/chat` работают под обычной
  JWT-сессией репетитора поверх плоских инструментов `McpToolCatalog.rawTools()` (без `oneOf`).
- Миграций БД и хранения ключей на сервере нет: `baseUrl`, `apiKey` (необязателен для Ollama) и
  `model` хранятся только в `localStorage` (`infsys_assistant_config`) и передаются заголовками
  `X-LLM-Base-Url` / `X-LLM-Api-Key` / `X-LLM-Model`. История чата хранится в `localStorage`
  по `user.id` (`infsys_assistant_history_<id>`).
- Ошибки внешнего LLM-провайдера (включая upstream `401`/`403`) возвращаются как `502`
  (`LLM_AUTH_ERROR` / `LLM_ERROR`), чтобы `api/client.js` не завершал сессию репетитора.
- Опасные/необратимые действия (`cancel_lesson`, `complete_lesson`, `delete_*`,
  `archive_template_lesson`, `generate_student_share_link`, `revoke_student_share_link`) не
  выполняются автоматически: backend возвращает `pendingAction`, а `AssistantWidget` показывает
  карточку «Подтвердить / Отмена». После успешной записи отправляется событие `infsys:data-changed`,
  по которому страницы обновляют данные.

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
