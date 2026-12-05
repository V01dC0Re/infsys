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
    *)
        sed -n '2,12p' "$0" | sed 's/^# \{0,1\}//'
        exit 1
        ;;
esac