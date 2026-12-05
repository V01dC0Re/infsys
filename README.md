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
│       │   │   ├── curriculum/    # шаблоны курсов и учебные планы
│       │   │   ├── workspace/     # рабочее место урока и доска
│       │   │   ├── students/      # профили учеников
│       │   │   └── materials/     # файлы и квоты
│       │   └── resources/
│       │       ├── application.yml
│       │       └── db/migration/  # миграции Flyway
│       │           ├── V1__init_schema.sql
│       │           └── V2__functions_and_triggers.sql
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
и содержит 17 таблиц:

`user_accounts`, `student_profiles`, `recurring_rules`, `lessons`,
`course_templates`, `template_topics`, `study_plans`, `plan_items`,
`lesson_topic_assignments`, `preparation_checklists`, `homeworks`, `materials`,
`lesson_materials` (M:N), `plan_item_materials` (M:N), `board_scenes`,
`storage_accounts`, `refresh_sessions`.

Схема включает ограничения целостности (`CHECK`, `UNIQUE`, внешние ключи),
индексы и PL/pgSQL-функции (`cancel_lesson_and_reassign`, проверка пересечений).

## Запуск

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

### Быстрый запуск одним скриптом

```bash
./run.sh            # поднять всё (PostgreSQL, backend, frontend)
./run.sh status     # что сейчас запущено
./run.sh logs       # последние строки логов
./run.sh stop       # остановить backend и frontend
./run.sh restart    # перезапустить
```

Скрипт пишет логи в `.run/backend.log` и `.run/frontend.log`, проверяет занятость портов
5433, 8080 и 5173 и ставит зависимости frontend, если их нет. После запуска приложение
доступно на <http://localhost:5173/>.
