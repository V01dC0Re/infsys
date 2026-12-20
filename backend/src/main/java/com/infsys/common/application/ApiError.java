package com.infsys.common.application;

import java.util.Map;

/**
 * Доменная ошибка в контрактном виде: одинаково отдаётся REST-контроллерами
 * и MCP-инструментами.
 */
public record ApiError(String code, String message, Map<String, String> fieldErrors) {
    public ApiError {
        fieldErrors = fieldErrors == null ? Map.of() : Map.copyOf(fieldErrors);
    }

    public static ApiError of(String code, String message) {
        return new ApiError(code, message, Map.of());
    }

    public static ApiError validation(Map<String, String> fieldErrors) {
        return new ApiError("VALIDATION_ERROR", "Некорректные данные запроса", fieldErrors);
    }
}
