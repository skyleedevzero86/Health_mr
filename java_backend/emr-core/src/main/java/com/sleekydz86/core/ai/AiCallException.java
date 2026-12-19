package com.sleekydz86.core.ai;

public class AiCallException extends RuntimeException {

    private final AiErrorKind kind;
    private final int statusCode;

    public AiCallException(AiErrorKind kind, int statusCode, String message) {
        super(message);
        this.kind = kind;
        this.statusCode = statusCode;
    }

    public AiErrorKind kind() {
        return kind;
    }

    public int statusCode() {
        return statusCode;
    }
}
