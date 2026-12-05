package com.corescheduler.api;

import com.corescheduler.service.ScheduleNotFoundException;
import com.corescheduler.auth.ExternalAuthenticationException;
import org.quartz.ObjectAlreadyExistsException;
import org.quartz.SchedulerException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

@RestControllerAdvice
public class ApiExceptionHandler {

    private static final Logger LOGGER = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public org.springframework.http.ResponseEntity<ApiError> handleValidation(
            MethodArgumentNotValidException exception) {
        Map<String, String> details = new LinkedHashMap<String, String>();
        for (FieldError fieldError : exception.getBindingResult().getFieldErrors()) {
            details.put(fieldError.getField(), fieldError.getDefaultMessage());
        }
        return response(HttpStatus.BAD_REQUEST, "Request validation failed", details);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public org.springframework.http.ResponseEntity<ApiError> handleBadRequest(IllegalArgumentException exception) {
        return response(HttpStatus.BAD_REQUEST, exception.getMessage(), Collections.<String, String>emptyMap());
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public org.springframework.http.ResponseEntity<ApiError> handleMalformedRequest(
            HttpMessageNotReadableException exception) {
        return response(HttpStatus.BAD_REQUEST, "Malformed or unreadable JSON request",
                Collections.<String, String>emptyMap());
    }

    @ExceptionHandler(ScheduleNotFoundException.class)
    public org.springframework.http.ResponseEntity<ApiError> handleNotFound(ScheduleNotFoundException exception) {
        return response(HttpStatus.NOT_FOUND, exception.getMessage(), Collections.<String, String>emptyMap());
    }

    @ExceptionHandler(ObjectAlreadyExistsException.class)
    public org.springframework.http.ResponseEntity<ApiError> handleConflict(ObjectAlreadyExistsException exception) {
        return response(HttpStatus.CONFLICT, "Schedule already exists", Collections.<String, String>emptyMap());
    }

    @ExceptionHandler(ExternalAuthenticationException.class)
    public org.springframework.http.ResponseEntity<ApiError> handleAuthenticationFailure(
            ExternalAuthenticationException exception) {
        HttpStatus status = exception.getHttpStatus();
        if (status.is5xxServerError()) {
            LOGGER.warn("External authentication service failed: {}", exception.getMessage());
        }
        return response(status, exception.getMessage(), Collections.<String, String>emptyMap());
    }

    @ExceptionHandler(SchedulerException.class)
    public org.springframework.http.ResponseEntity<ApiError> handleSchedulerFailure(SchedulerException exception) {
        LOGGER.error("Quartz scheduler operation failed", exception);
        return response(HttpStatus.INTERNAL_SERVER_ERROR, "Scheduler operation failed",
                Collections.<String, String>emptyMap());
    }

    @ExceptionHandler(IllegalStateException.class)
    public org.springframework.http.ResponseEntity<ApiError> handleInvalidStoredState(IllegalStateException exception) {
        LOGGER.error("Scheduler state could not be read", exception);
        return response(HttpStatus.INTERNAL_SERVER_ERROR, "Scheduler state is invalid",
                Collections.<String, String>emptyMap());
    }

    private org.springframework.http.ResponseEntity<ApiError> response(
            HttpStatus status, String message, Map<String, String> details) {
        return org.springframework.http.ResponseEntity.status(status)
                .body(new ApiError(status.value(), message, details));
    }
}
