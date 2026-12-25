package com.infsys.common.api;

import com.infsys.common.application.ApiError;
import com.infsys.common.application.ApiErrors;
import com.infsys.common.application.ConflictException;
import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.common.application.UnauthorizedException;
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

import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<ErrorResponse> validationError(MethodArgumentNotValidException exception) {
        var fieldErrors = new LinkedHashMap<String, String>();
        for (var error : exception.getBindingResult().getFieldErrors()) {
            fieldErrors.putIfAbsent(error.getField(), error.getDefaultMessage());
        }
        return ResponseEntity.badRequest().body(toResponse(ApiError.validation(fieldErrors)));
    }

    @ExceptionHandler({
            MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class,
            HttpMessageNotReadableException.class
    })
    ResponseEntity<ErrorResponse> malformedRequest() {
        return ResponseEntity.badRequest()
                .body(toResponse(ApiError.of("BAD_REQUEST", "Некорректный формат параметров запроса")));
    }

    @ExceptionHandler({
            IllegalArgumentException.class,
            ResourceNotFoundException.class,
            ConflictException.class,
            IllegalStateException.class,
            ObjectOptimisticLockingFailureException.class,
            DataIntegrityViolationException.class,
            JpaSystemException.class
    })
    ResponseEntity<ErrorResponse> domainError(RuntimeException exception) {
        var error = ApiErrors.translate(exception);
        return ResponseEntity.status(statusOf(error.code())).body(toResponse(error));
    }

    private static HttpStatus statusOf(String code) {
        return switch (code) {
            case "NOT_FOUND" -> HttpStatus.NOT_FOUND;
            case "BAD_REQUEST" -> HttpStatus.BAD_REQUEST;
            default -> HttpStatus.CONFLICT;
        };
    }

    @ExceptionHandler(UnauthorizedException.class)
    ResponseEntity<ErrorResponse> unauthorized(UnauthorizedException exception) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ErrorResponse("UNAUTHORIZED", exception.getMessage(), Map.of()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<ErrorResponse> payloadTooLarge() {
        return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                .body(toResponse(ApiError.of("PAYLOAD_TOO_LARGE",
                        "Размер файла превышает допустимый предел")));
    }

    static ErrorResponse toResponse(ApiError error) {
        return new ErrorResponse(error.code(), error.message(), error.fieldErrors());
    }

    public record ErrorResponse(String code, String message, Map<String, String> fieldErrors) {
    }
}
