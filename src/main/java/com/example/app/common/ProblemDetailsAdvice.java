package com.example.app.common;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Turns every exception raised in or around a controller into application/problem+json. Spring MVC's
 * own exceptions (404, 405, 415, unreadable JSON, ...) come through {@link ResponseEntityExceptionHandler}
 * and only get errorCode and requestId added.
 */
@RestControllerAdvice
public class ProblemDetailsAdvice extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ProblemDetailsAdvice.class);

    @ExceptionHandler(ApiException.class)
    ResponseEntity<Object> api(ApiException ex, HttpServletRequest request) {
        return respond(ex.status(), Problems.body(ex.status(), ex.errorCode(), ex.getMessage(), request), null);
    }

    /** {@code @PreAuthorize} failures. Missing or bad tokens never get here, see SecurityConfig. */
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<Object> forbidden(HttpServletRequest request) {
        return respond(
                HttpStatus.FORBIDDEN,
                Problems.body(HttpStatus.FORBIDDEN, "AUTH_FORBIDDEN", "Insufficient role", request),
                null);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Object> unexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled error", ex);
        HttpStatus status = HttpStatus.INTERNAL_SERVER_ERROR;
        return respond(
                status,
                Problems.body(status, Problems.codeFor(status), "Something went wrong on our side.", request),
                null);
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldIssue> errors = ex.getBindingResult().getFieldErrors().stream()
                .sorted(Comparator.comparing(FieldError::getField))
                .map(e ->
                        fieldError(e.getField(), e.isBindingFailure() ? "has an invalid value" : e.getDefaultMessage()))
                .toList();
        return validationFailed(errors, headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleHandlerMethodValidationException(
            HandlerMethodValidationException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        List<FieldIssue> errors = ex.getParameterValidationResults().stream()
                .flatMap(result -> result.getResolvableErrors().stream()
                        .map(error -> fieldError(
                                pathOf(result.getMethodParameter().getParameterName(), error),
                                error.getDefaultMessage())))
                .toList();
        return validationFailed(errors, headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (BodyLimitFilter.isTooLarge(ex)) {
            String detail = ex.getMostSpecificCause().getMessage();
            return respond(
                    HttpStatus.CONTENT_TOO_LARGE,
                    Problems.body(HttpStatus.CONTENT_TOO_LARGE, "CONTENT_TOO_LARGE", detail, servlet(request)),
                    headers);
        }
        return super.handleHttpMessageNotReadable(ex, headers, status, request);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(
            Exception ex, Object body, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        if (status.is5xxServerError()) {
            log.error("Request failed", ex);
        }
        String detail = body instanceof ProblemDetail problem ? problem.getDetail() : ex.getMessage();
        return respond(status, Problems.body(status, Problems.codeFor(status), detail, servlet(request)), headers);
    }

    private ResponseEntity<Object> validationFailed(List<FieldIssue> errors, HttpHeaders headers, WebRequest request) {
        Map<String, Object> body = Problems.body(
                HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "Request validation failed", servlet(request));
        body.put("errors", errors);
        return respond(HttpStatus.BAD_REQUEST, body, headers);
    }

    private static ResponseEntity<Object> respond(
            HttpStatusCode status, Map<String, Object> body, HttpHeaders headers) {
        return ResponseEntity.status(status)
                .headers(headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(body);
    }

    /** One entry of {@code errors[]}: the field path and what is wrong with it. */
    public record FieldIssue(String path, String message) {}

    private static FieldIssue fieldError(String path, String message) {
        return new FieldIssue(path, message);
    }

    private static String pathOf(String parameter, MessageSourceResolvable error) {
        return error instanceof FieldError field ? parameter + "." + field.getField() : parameter;
    }

    private static HttpServletRequest servlet(WebRequest request) {
        return ((ServletWebRequest) request).getRequest();
    }
}
