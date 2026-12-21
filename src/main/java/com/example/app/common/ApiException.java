package com.example.app.common;

import org.springframework.http.HttpStatus;

/**
 * Throw this from anywhere to answer with a problem document. {@code errorCode} is the stable value
 * clients branch on; {@code detail} is for humans.
 *
 * <pre>throw new ApiException(HttpStatus.CONFLICT, "AUTH_EMAIL_TAKEN", "Email is already registered");</pre>
 */
public class ApiException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;

    public ApiException(HttpStatus status, String errorCode, String detail) {
        super(detail);
        this.status = status;
        this.errorCode = errorCode;
    }

    public static ApiException notFound(String detail) {
        return new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", detail);
    }

    public HttpStatus status() {
        return status;
    }

    public String errorCode() {
        return errorCode;
    }
}
