package com.infsys.common.application;

import org.springframework.dao.DataAccessException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

import java.sql.SQLException;

/**
 * Единый перевод доменных исключений в {@link ApiError}.
 *
 * <p>Раньше правила жили только в {@code ApiExceptionHandler}; теперь их
 * используют и REST, и MCP-адаптер, чтобы коды ошибок совпадали.
 */
public final class ApiErrors {
    /**
     * SQLSTATE, который поднимает триггер {@code check_lesson_overlap}
     * (миграция V4). Собственный код нужен, чтобы не разбирать текст
     * исключения: формулировку можно поменять, не ломая контракт.
     */
    public static final String SLOT_CONFLICT_SQLSTATE = "PZ001";
    public static final String VERSION_CONFLICT_MESSAGE =
            "Запись была изменена другим запросом. Обновите данные и повторите попытку.";

    private ApiErrors() {
    }

    /**
     * Возвращает {@code null}, если исключение не относится к доменным/БД-ошибкам.
     */
    public static ApiError translate(Throwable exception) {
        if (exception instanceof ConflictException conflict) {
            return ApiError.of(conflict.getCode(), conflict.getMessage());
        }
        if (exception instanceof ResourceNotFoundException notFound) {
            return ApiError.of("NOT_FOUND", notFound.getMessage());
        }
        if (exception instanceof IllegalArgumentException badRequest) {
            return ApiError.of("BAD_REQUEST", badRequest.getMessage());
        }
        if (exception instanceof IllegalStateException conflict) {
            return ApiError.of("CONFLICT", conflict.getMessage());
        }
        if (exception instanceof ObjectOptimisticLockingFailureException) {
            return ApiError.of("VERSION_CONFLICT", VERSION_CONFLICT_MESSAGE);
        }
        if (exception instanceof DataAccessException dataAccess) {
            if (SLOT_CONFLICT_SQLSTATE.equals(sqlStateOf(dataAccess))) {
                return ApiError.of("SLOT_CONFLICT",
                        "Занятие пересекается с другим занятием преподавателя (с учётом буфера)");
            }
            return ApiError.of("CONFLICT", "Операция нарушает ограничения целостности данных");
        }
        return null;
    }

    /**
     * Ищет SQLSTATE в цепочке причин. Драйвер PostgreSQL бросает
     * {@link SQLException}, но обёртки Hibernate/Spring могут прятать его
     * на любом уровне, а несколько ошибок приходят через
     * {@link SQLException#getNextException()}. Тип драйвера здесь не важен:
     * используется только стандартный JDBC API.
     */
    private static String sqlStateOf(Throwable throwable) {
        for (var current = throwable; current != null; current = current.getCause()) {
            if (current instanceof SQLException sqlException) {
                var state = firstSqlState(sqlException);
                if (state != null) {
                    return state;
                }
            }
        }
        return null;
    }

    private static String firstSqlState(SQLException sqlException) {
        for (var current = sqlException; current != null; current = current.getNextException()) {
            var state = current.getSQLState();
            if (state != null) {
                return state;
            }
        }
        return null;
    }
}
