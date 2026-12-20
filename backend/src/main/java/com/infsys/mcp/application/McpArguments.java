package com.infsys.mcp.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.infsys.common.application.ApiError;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Разбор и валидация аргументов MCP-инструментов теми же правилами, что и
 * REST-запросы: Jackson + jakarta.validation, ошибки — в формате ApiError.
 */
public class McpArguments {
    private final ObjectMapper mapper;
    private final Validator validator;

    public McpArguments(ObjectMapper mapper, Validator validator) {
        this.mapper = mapper;
        this.validator = validator;
    }

    public <T> T parse(Map<String, Object> arguments, Class<T> type) {
        T value;
        try {
            value = mapper.convertValue(arguments == null ? Map.of() : arguments, type);
        } catch (IllegalArgumentException exception) {
            throw new McpArgumentException(ApiError.of("BAD_REQUEST", "Некорректный формат параметров инструмента"));
        }
        var violations = validator.validate(value);
        if (!violations.isEmpty()) {
            var fieldErrors = new LinkedHashMap<String, String>();
            for (ConstraintViolation<T> violation : violations) {
                fieldErrors.putIfAbsent(propertyName(violation), violation.getMessage());
            }
            throw new McpArgumentException(ApiError.validation(fieldErrors));
        }
        return value;
    }

    private static String propertyName(ConstraintViolation<?> violation) {
        var path = violation.getPropertyPath().toString();
        int separator = path.lastIndexOf('.');
        return separator >= 0 ? path.substring(separator + 1) : path;
    }

    public static class McpArgumentException extends RuntimeException {
        private final ApiError error;

        public McpArgumentException(ApiError error) {
            super(error.message());
            this.error = error;
        }

        public ApiError getError() {
            return error;
        }
    }
}
