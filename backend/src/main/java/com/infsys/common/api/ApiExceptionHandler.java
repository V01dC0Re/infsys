package com.infsys.common.api;

import com.infsys.common.application.ConflictException;
import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.common.application.UnauthorizedException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {

    /**
     * SQLSTATE, который поднимает триггер {@code check_lesson_overlap}
     * (миграция V4). Собственный код нужен, чтобы не разбирать текст
     * исключения: формулировку можно поменять, не ломая HTTP-контракт.
     */
    private static final String SLOT_CONFLICT_SQLSTATE = "PZ001";

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ErrorResponse> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("BAD_REQUEST", exception.getMessage(), Map.of()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorResponse> validationError(MethodArgumentNotValidException exception) {
        var fieldErrors = new LinkedHashMap<String, String>();
        for (var error : exception.getBindingResult().getFieldErrors()) {
            fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("VALIDATION_ERROR", "Некорректные данные запроса", fieldErrors));
    }

    @ExceptionHandler({
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class,
            HttpMessageNotReadableException.class
    })
    ResponseEntity<ErrorResponse> malformedRequest() {
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("BAD_REQUEST", "Некорректный формат параметров запроса", Map.of()));
    }

    @ExceptionHandler(UnauthorizedException.class)
    ResponseEntity<ErrorResponse> unauthorized(UnauthorizedException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("UNAUTHORIZED", exception.getMessage(), Map.of()));
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    ResponseEntity<ErrorResponse> notFound(ResourceNotFoundException exception) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ErrorResponse("NOT_FOUND", exception.getMessage(), Map.of()));
    }

    @ExceptionHandler(ConflictException.class)
    ResponseEntity<ErrorResponse> conflict(ConflictException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse(exception.getCode(), exception.getMessage(), Map.of()));
    }

    @ExceptionHandler(IllegalStateException.class)
    ResponseEntity<ErrorResponse> unavailable(IllegalStateException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("CONFLICT", exception.getMessage(), Map.of()));
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    ResponseEntity<ErrorResponse> optimisticLock() {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("VERSION_CONFLICT",
                        "Запись была изменена другим запросом. Обновите данные и повторите попытку.",
                        Map.of()));
    }

    @ExceptionHandler({DataIntegrityViolationException.class, JpaSystemException.class})
    ResponseEntity<ErrorResponse> databaseConstraintOrTrigger(DataAccessException exception) {
        if (SLOT_CONFLICT_SQLSTATE.equals(sqlStateOf(exception))) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(new ErrorResponse("SLOT_CONFLICT",
                            "Занятие пересекается с другим занятием преподавателя (с учётом буфера)",
                            Map.of()));
        }
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ErrorResponse("CONFLICT",
                        "Операция нарушает ограничения целостности данных",
                        Map.of()));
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

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ErrorResponse> payloadTooLarge() {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(new ErrorResponse("PAYLOAD_TOO_LARGE",
                        "Размер файла превышает допустимый предел",
                        Map.of()));
    }

    public record ErrorResponse(String code, String message, Map<String, String> fieldErrors) {
    }
}
