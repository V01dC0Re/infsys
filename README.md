# Web-органайзер и оркестратор учебного процесса репетитора

Курсовой проект ИТМО. Модульный монолит: React (SPA) + Spring Boot + PostgreSQL.

## Структура репозитория

```
infsys/
├── docs/                     # LaTeX-документация (concept, SRS, architecture)
├── backend/                  # Серверное приложение (Spring Boot, Java 17)
│   ├── pom.xml
│   └── src/
│       ├── main/
│       │   ├── java/com/infsys/
│       │   │   ├── InfsysApplication.java
│       │   │   ├── common/        # общая инфраструктура
│       │   │   ├── identity/      # API, доступ, аутентификация
│       │   │   ├── schedule/      # расписание и свободные окна
│       │   │   ├── preparation/   # панель подготовки и чек-листы
│       │   │   ├── curriculum/    # шаблоны курсов и курсы учеников
│       │   │   ├── students/      # профили учеников
│       │   │   └── materials/     # файлы и квоты
│       │   └── resources/
│       │       ├── application.yml
│       │       └── db/migration/  # миграции Flyway (V1–V10)
│       └── test/
├── frontend/                 # Клиентское SPA (React + Vite)
│   ├── package.json
│   ├── vite.config.js
│   ├── index.html
│   └── src/
│       ├── main.jsx
│       ├── App.jsx
│       ├── api/
│       ├── components/
│       └── pages/
└── docker-compose.yml        # Локальный PostgreSQL 16
```

Каждый модуль `backend` содержит пакеты `api`, `application`, `domain`, `persistence`
(разделение контроллеров, сервисов, доменных объектов и доступа к данным).

## База данных

Схема соответствует разделу «Модель данных» документа `docs/architecture.tex`
и содержит 14 таблиц:

`user_accounts`, `student_profiles`, `recurring_rules`, `lessons`,
`course_templates`, `template_lessons`, `student_courses`, `student_lessons`,
`hidden_template_lessons`, `materials`, `template_course_materials` (M:N),
`template_lesson_materials` (M:N), `student_course_materials` (M:N),
`student_lesson_materials` (M:N), `student_lesson_hidden_materials` (M:N),
`student_lesson_material_snapshot` (M:N), `refresh_sessions`.

Модель курса ученика описана в [docs/course-inheritance.md](docs/course-inheritance.md):
структура копируется из шаблона один раз, контент (и материалы) наследуется до прохождения
(разреженные оверлеи полей), прохождение замораживает контент снимком.
Материалы крепятся к курсу и уроку курса: у урока ученика — дельта (скрыть файл шаблона / добавить свой),
у курса — переопределение набора шаблона; у пройденного урока список фиксируется снимком.

Схема включает ограничения целостности (`CHECK`, `UNIQUE`, внешние ключи),
индексы и PL/pgSQL-функции (`cancel_lesson_and_reassign`, проверка пересечений).

## Запуск

Требуется **JDK 17** (проект собран под него; на JDK 21+ падают тесты и возможны
сюрпризы при запуске). Проверить: `java -version`.

1. Поднять БД:

   ```bash
   docker compose up -d
   ```

2. Backend (Flyway применит миграции автоматически):

   ```bash
   cd backend
   mvn spring-boot:run
   ```

3. Frontend:

   ```bash
   cd frontend
   npm install
   npm run dev
   ```

Backend слушает <http://localhost:8080>, API — по префиксу `/api/v1`.
Vite проксирует `/api` на backend, поэтому фронтенд работает с того же origin.

### Быстрый запуск одним скриптом

```bash
./run.sh            # поднять всё (PostgreSQL, backend, frontend)
./run.sh status     # что сейчас запущено
./run.sh logs       # последние строки логов
./run.sh stop       # остановить backend и frontend
./run.sh restart    # перезапустить
```

Скрипт пишет логи в `.run/backend.log` и `.run/frontend.log`, проверяет занятость портов
5433, 8080 и 5173, ставит зависимости frontend, если их нет, и сам подставляет
`JAVA_HOME` для JDK 17. После запуска приложение доступно на <http://localhost:5173/>.

### Что уже работает в интерфейсе

- **Календарь** (`/`) — сетка уроков и свободных окон, создание разовых и еженедельных регулярных занятий, перенос и отмена.
- **Ученики и курсы** (`/students`) — профили, индивидуальные курсы, привязка уроков к занятиям, материалы курса и уроков с наследованием из шаблона.
- **Шаблоны курсов** (`/templates`) — библиотека мастер-шаблонов, их уроки и материалы курса/уроков.
- **Подготовка** (`/preparation`) — дневной дашборд готовности уроков с чек-листами на выбранную дату.
- **Материалы** (`/materials`) — файловая библиотека с квотой 1 ГБ, предпросмотром, скачиванием, удалением и прикреплением к курсам и урокам курсов.

### Демо-данные

База наполняется отдельным SQL-скриптом, а не при старте backend.
Две команды в `run.sh`:

```bash
./run.sh reset    # очистить все таблицы (схема и миграции остаются)
./run.sh seed     # наполнить демо-данными (только в пустую базу)
./run.sh demo     # reset + seed одной командой
```

`db/reset.sql` чистит все таблицы и сбрасывает идентификаторы, кроме
`flyway_schema_history`. `db/seed.sql` создаёт преподавателя `demo@example.test`
(пароль `demo`), 8 учеников, 4 шаблона с 14 уроками (2 архивных), 10 курсов
учеников с переопределениями и пройденными уроками и 17 занятий — прошедшие,
будущие, отменённое, перенесённое и повторяющееся. Скрипт можно применять
и напрямую:

```bash
docker exec -i infsys-postgres psql -U infsys -d infsys < db/seed.sql
```

### Тесты

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk mvn -f backend/pom.xml test
```

Интеграционные тесты (`PersistenceTest`, `*IntegrationTest`) пропускаются без
`PERSISTENCE_TEST_DB_URL`; подробности — в [docs/backend-guide.md](docs/backend-guide.md).

Чтобы прогнать их на отдельной базе, не задевая рабочие данные:

```bash
docker exec infsys-postgres psql -U infsys -d postgres -c "CREATE DATABASE infsys_test OWNER infsys;"
PERSISTENCE_TEST_DB_URL=jdbc:postgresql://localhost:5433/infsys_test \
PERSISTENCE_TEST_DB_USERNAME=infsys PERSISTENCE_TEST_DB_PASSWORD=infsys \
JAVA_HOME=/usr/lib/jvm/java-17-openjdk mvn -f backend/pom.xml test
```

Фронтенд:

```bash
npm --prefix frontend test    # Vitest + Testing Library
npm --prefix frontend run lint  # ESLint
npm --prefix frontend run build
```
