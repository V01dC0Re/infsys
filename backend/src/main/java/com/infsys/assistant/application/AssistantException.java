package com.infsys.assistant.application;

public class AssistantException extends RuntimeException {
    private final int statusCode;
    private final String code;

    public AssistantException(int statusCode, String code, String message) {
        super(message);
        this.statusCode = statusCode;
        this.code = code;
    }

    public int getStatusCode() {
        return statusCode;
    }

    public String getCode() {
        return code;
    }
}
