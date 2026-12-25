#!/usr/bin/env bash
# Запуск локального окружения: PostgreSQL + Spring Boot + Vite.
# Использование:
#   ./run.sh            запустить всё и остаться в логах
#   ./run.sh start      запустить всё в фоне
#   ./run.sh stop       остановить backend и frontend
#   ./run.sh restart    перезапустить
#   ./run.sh status     показать состояние
#   ./run.sh logs       показать логи backend и frontend
#   ./run.sh backend    только backend
#   ./run.sh frontend   только frontend
#   ./run.sh reset      очистить данные (схема и миграции остаются)
#   ./run.sh seed       наполнить демо-данными (нужна пустая база)
#   ./run.sh seed-files восстановить демо-файлы без сброса базы
#   ./run.sh demo       reset + seed

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BACKEND_LOG="$ROOT/.run/backend.log"
FRONTEND_LOG="$ROOT/.run/frontend.log"
BACKEND_PATTERN="spring-boot:run|InfsysApplication"
FRONTEND_PATTERN="vite"

mkdir -p "$ROOT/.run"

backend_up() {
    pgrep -f "$BACKEND_PATTERN" >/dev/null 2>&1
}

frontend_up() {
    pgrep -f "$FRONTEND_PATTERN" >/dev/null 2>&1
}

port_busy() {
    ss -ltn 2>/dev/null | grep -q ":$1 " || netstat -ltn 2>/dev/null | grep -q ":$1 "
}

# Проект собран под Java 17. На более новых JDK падают тесты (Mockito не умеет
# мокать классы на Java 27), а spring-boot:run может вести себя непредсказуемо.
# Поэтому ищем JDK 17 даже если JAVA_HOME указывает на что-то новее.
java_major() {
    "$1/bin/java" -version 2>&1 | sed -n 's/.*version "\([0-9]*\).*/\1/p' | head -1
}

use_java17() {
    if [[ -n "${JAVA_HOME:-}" ]] && [[ -x "$JAVA_HOME/bin/java" ]] && [[ "$(java_major "$JAVA_HOME")" == "17" ]]; then
        return 0
    fi
    local candidate
    for candidate in /usr/lib/jvm/java-17-openjdk /usr/lib/jvm/java-17-openjdk-amd64 \
                     /usr/lib/jvm/temurin-17-jdk /Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home; do
        if [[ -x "$candidate/bin/java" ]] && [[ "$(java_major "$candidate")" == "17" ]]; then
            export JAVA_HOME="$candidate"
            echo "→ JAVA_HOME=$JAVA_HOME"
            return 0
        fi
    done
    echo '  предупреждение: JDK 17 не найден, использую текущий java'
    return 0
}

wait_for() {
    local description="$1" port="$2" timeout="${3:-90}" elapsed=0
    printf 'Жду %s' "$description"
    while ! port_busy "$port"; do
        if [[ "$elapsed" -ge "$timeout" ]]; then
            printf ' — не дождался за %s с\n' "$timeout"
            return 1
        fi
        printf '.'
        sleep 2
        elapsed=$((elapsed + 2))
    done
    printf ' — готово\n'
}

start_db() {
    echo '→ PostgreSQL'
    if ! command -v docker >/dev/null 2>&1; then
        echo '  docker не найден: поднимите PostgreSQL на порту 5433 сами'
        return 0
    fi
    docker compose -f "$ROOT/docker-compose.yml" up -d postgres >/dev/null
    wait_for 'PostgreSQL (5433)' 5433 60 || exit 1
}

# Выполняет SQL-файл из db/ в текущей базе через контейнер.
psql_file() {
    local file="$1"
    if ! command -v docker >/dev/null 2>&1; then
        echo "✗ docker не найден: примените файл сами — psql -U infsys -d infsys < $file"
        exit 1
    fi
    start_db
    docker exec -i infsys-postgres psql -v ON_ERROR_STOP=1 -q -U infsys -d infsys -f - < "$file"
}

reset_data() {
    echo '→ Очищаю данные приложения'
    psql_file "$ROOT/db/reset.sql"
    echo '  готово: все таблицы пусты, схема и миграции на месте'
}

# Maven запускает backend из каталога backend; относительный путь читается оттуда.
seed_files() {
    local storage="${MATERIALS_STORAGE_DIR:-.data/materials}" file key size
    [[ "$storage" = /* ]] || storage="$ROOT/backend/$storage"
    mkdir -p "$storage"
    for file in "$ROOT"/db/materials/seed-*; do
        key="${file##*/}"
        if [[ ! -e "$storage/$key" ]]; then
            cp -- "$file" "$storage/$key"
        fi
        size=$(wc -c < "$storage/$key")
        docker exec infsys-postgres psql -q -v ON_ERROR_STOP=1 -U infsys -d infsys \
            -c "UPDATE materials SET size_bytes = $size WHERE storage_key = '$key';"
    done
}

seed_data() {
    echo '→ Наполняю демо-данными'
    psql_file "$ROOT/db/seed.sql" >/dev/null
    seed_files
    docker exec infsys-postgres psql -t -A -U infsys -d infsys -c "
        select '  учеников ' || (select count(*) from student_profiles)
            || ', шаблонов ' || (select count(*) from course_templates)
            || ', уроков шаблона ' || (select count(*) from template_lessons)
            || ', курсов ' || (select count(*) from student_courses)
            || ', занятий ' || (select count(*) from lessons);"
}

stop_db() {
    echo '→ Останавливаю PostgreSQL'
    docker compose -f "$ROOT/docker-compose.yml" stop postgres >/dev/null 2>&1 || true
}

prepare_frontend() {
    if [[ ! -d "$ROOT/frontend/node_modules" ]]; then
        echo '→ Устанавливаю зависимости frontend'
        (cd "$ROOT/frontend" && npm install)
    fi
}

start_backend() {
    if port_busy 8080; then
        if backend_up; then
            echo '→ Backend уже работает на 8080'
            return 0
        fi
        echo '✗ Порт 8080 занят другим процессом. Освободите его:'
        echo '    pkill -f "spring-boot:run"; pkill -f InfsysApplication'
        exit 1
    fi
    echo '→ Backend (Maven), лог: .run/backend.log'
    use_java17
    (cd "$ROOT" && nohup mvn -B -f backend/pom.xml spring-boot:run >"$BACKEND_LOG" 2>&1 &)
    wait_for 'backend (8080)' 8080 120 || {
        tail -30 "$BACKEND_LOG"
        exit 1
    }
}

start_frontend() {
    if port_busy 5173; then
        echo '→ Frontend уже работает на 5173'
        return 0
    fi
    prepare_frontend
    echo '→ Frontend (Vite), лог: .run/frontend.log'
    (cd "$ROOT/frontend" && nohup npm run dev -- --host 127.0.0.1 >"$FRONTEND_LOG" 2>&1 &)
    wait_for 'frontend (5173)' 5173 90 || {
        tail -30 "$FRONTEND_LOG"
        exit 1
    }
}

stop_all() {
    echo '→ Останавливаю frontend и backend'
    pkill -f "$FRONTEND_PATTERN" >/dev/null 2>&1 || true
    pkill -f "$BACKEND_PATTERN" >/dev/null 2>&1 || true
    sleep 2
    port_busy 8080 && echo '  предупреждение: 8080 всё ещё занят'
    port_busy 5173 && echo '  предупреждение: 5173 всё ещё занят'
    return 0
}

status() {
    printf 'PostgreSQL 5433: '; port_busy 5433 && echo 'занят' || echo 'свободен'
    printf 'Backend    8080: '; port_busy 8080 && echo 'занят' || echo 'свободен'
    printf 'Frontend   5173: '; port_busy 5173 && echo 'занят' || echo 'свободен'
    echo
    echo 'http://localhost:5173/'
}

case "${1:-start}" in
    start)
        start_db
        start_backend
        start_frontend
        status
        ;;
    stop)
        stop_all
        status
        ;;
    restart)
        stop_all
        start_db
        start_backend
        start_frontend
        status
        ;;
    status)
        status
        ;;
    logs)
        echo '=== backend ==='
        tail -40 "$BACKEND_LOG" 2>/dev/null || echo 'лога нет'
        echo '=== frontend ==='
        tail -20 "$FRONTEND_LOG" 2>/dev/null || echo 'лога нет'
        ;;
    backend)
        start_db
        start_backend
        status
        ;;
    frontend)
        start_frontend
        status
        ;;
    db)
        start_db
        ;;
    db-stop)
        stop_db
        ;;
    reset)
        reset_data
        ;;
    seed)
        seed_data
        ;;
    seed-files)
        start_db
        seed_files
        echo '  демо-файлы восстановлены'
        ;;
    demo)
        reset_data
        seed_data
        ;;
    *)
        sed -n '2,12p' "$0" | sed 's/^# \{0,1\}//'
        exit 1
        ;;
esac