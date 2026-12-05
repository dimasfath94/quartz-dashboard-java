package com.corescheduler.auth;

import org.springframework.http.HttpStatus;

public class ExternalAuthenticationException extends RuntimeException {

    private final HttpStatus httpStatus;

    public ExternalAuthenticationException(HttpStatus httpStatus, String message) {
        super(message);
        this.httpStatus = httpStatus;
    }

    public ExternalAuthenticationException(HttpStatus httpStatus, String message, Throwable cause) {
        super(message, cause);
        this.httpStatus = httpStatus;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }
}
