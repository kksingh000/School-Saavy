package com.schoolsaavy.common.web;

import com.schoolsaavy.common.exception.ApiExceptions;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.NoHandlerFoundException;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Translates exceptions into the exact JSON bodies the Laravel application
 * produced, so existing clients see no behavioural change.
 *
 * <p>Laravel's shapes, reproduced here:
 * <ul>
 *   <li>422 — {@code {"message": "<first error> (and N more errors)", "errors": {"field": ["..."]}}}</li>
 *   <li>401 — {@code {"message": "Unauthenticated."}}</li>
 *   <li>403 — {@code {"status": "error", "message": "..."}} (+ {@code error_code} where the
 *       source emitted one, e.g. {@code SCHOOL_DEACTIVATED})</li>
 *   <li>404 — {@code {"message": "No query results for model [X] id"}}</li>
 *   <li>405 — {@code {"message": "The GET method is not supported for this route."}}</li>
 * </ul>
 *
 * <p>Note: many PHP controllers catch {@code \Exception} themselves and return a
 * bespoke body (e.g. {@code AuthController::login} returns 401
 * {@code {"message": "Login failed", "error": ...}}). Those shapes are produced by
 * the migrated controllers directly; this advice is the fallback for everything else.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // -------------------------------------------------------------------------
    // Application exceptions
    // -------------------------------------------------------------------------

    @ExceptionHandler(ApiExceptions.Validation.class)
    public ResponseEntity<Map<String, Object>> handleValidation(ApiExceptions.Validation ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("message", ex.getMessage());
        body.put("errors", ex.getErrors());
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY).body(body);
    }

    @ExceptionHandler(ApiExceptions.ResourceNotFound.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(ApiExceptions.ResourceNotFound ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("message", ex.getMessage()));
    }

    @ExceptionHandler(ApiExceptions.Unauthenticated.class)
    public ResponseEntity<Map<String, Object>> handleUnauthenticated(ApiExceptions.Unauthenticated ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("message", ex.getMessage()));
    }

    /**
     * Forbidden responses use the {@code status}/{@code message} envelope because
     * that is what the PHP {@code CheckSchoolStatus} and {@code CheckSuperAdmin}
     * middleware emit.
     */
    @ExceptionHandler(ApiExceptions.Forbidden.class)
    public ResponseEntity<Map<String, Object>> handleForbidden(ApiExceptions.Forbidden ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "error");
        body.put("message", ex.getMessage());
        if (ex.getErrorCode() != null) {
            body.put("error_code", ex.getErrorCode());
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(body);
    }

    @ExceptionHandler(ApiExceptions.BusinessRule.class)
    public ResponseEntity<Map<String, Object>> handleBusinessRule(ApiExceptions.BusinessRule ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "error");
        body.put("message", ex.getMessage());
        return ResponseEntity.status(ex.getStatus()).body(body);
    }

    @ExceptionHandler(ApiExceptions.TooManyRequests.class)
    public ResponseEntity<Map<String, Object>> handleTooManyRequests(ApiExceptions.TooManyRequests ex) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "error");
        body.put("message", ex.getMessage());
        body.put("error_code", ex.getErrorCode());
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(body);
    }

    /** Catch-all for the remaining {@link ApiExceptions.ApiException} subtypes. */
    @ExceptionHandler(ApiExceptions.ApiException.class)
    public ResponseEntity<Map<String, Object>> handleApi(ApiExceptions.ApiException ex) {
        if (ex.getStatus().is5xxServerError()) {
            log.error("API exception: {}", ex.getMessage(), ex);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "error");
        body.put("message", ex.getMessage());
        if (ex.getErrorCode() != null) {
            body.put("error_code", ex.getErrorCode());
        }
        return ResponseEntity.status(ex.getStatus()).body(body);
    }

    // -------------------------------------------------------------------------
    // Bean Validation — reshaped into Laravel's 422 contract
    // -------------------------------------------------------------------------

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, Object>> handleBeanValidation(MethodArgumentNotValidException ex) {
        // TreeMap so field order is deterministic, as PHP's error bag is.
        Map<String, List<String>> errors = new TreeMap<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            errors.computeIfAbsent(fe.getField(), k -> new ArrayList<>())
                    .add(fe.getDefaultMessage());
        }
        ex.getBindingResult().getGlobalErrors().forEach(ge ->
                errors.computeIfAbsent(ge.getObjectName(), k -> new ArrayList<>())
                        .add(ge.getDefaultMessage()));
        return handleValidation(new ApiExceptions.Validation(errors));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Map<String, Object>> handleConstraintViolation(ConstraintViolationException ex) {
        Map<String, List<String>> errors = new TreeMap<>();
        for (ConstraintViolation<?> v : ex.getConstraintViolations()) {
            String path = v.getPropertyPath().toString();
            // Strip the "method.arg0." prefix Hibernate Validator adds for
            // method-level constraints, leaving the bare parameter name.
            String field = path.contains(".") ? path.substring(path.lastIndexOf('.') + 1) : path;
            errors.computeIfAbsent(field, k -> new ArrayList<>()).add(v.getMessage());
        }
        return handleValidation(new ApiExceptions.Validation(errors));
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Map<String, Object>> handleMissingParam(MissingServletRequestParameterException ex) {
        return handleValidation(ApiExceptions.Validation.of(
                ex.getParameterName(),
                "The " + ex.getParameterName() + " field is required."));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Map<String, Object>> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return handleValidation(ApiExceptions.Validation.of(
                ex.getName(),
                "The " + ex.getName() + " field is invalid."));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Map<String, Object>> handleUnreadableBody(HttpMessageNotReadableException ex) {
        // Laravel treats a malformed JSON body as an empty payload, so every
        // `required` rule fires. A single explicit message is clearer and still 422.
        return ResponseEntity.status(HttpStatus.UNPROCESSABLE_ENTITY)
                .body(Map.of("message", "The request body is malformed or missing.",
                        "errors", Map.of()));
    }

    // -------------------------------------------------------------------------
    // Spring Security
    // -------------------------------------------------------------------------

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<Map<String, Object>> handleAuthentication(AuthenticationException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("message", "Unauthenticated."));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<Map<String, Object>> handleAccessDenied(AccessDeniedException ex) {
        // Matches the PHP CheckUserType middleware, which uses the `success` envelope.
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("success", false);
        body.put("message", "Access denied.");
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(body);
    }

    // -------------------------------------------------------------------------
    // Routing
    // -------------------------------------------------------------------------

    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNoHandler(NoHandlerFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("message", ""));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Map<String, Object>> handleMethodNotSupported(
            HttpRequestMethodNotSupportedException ex) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(Map.of("message",
                        "The " + ex.getMethod() + " method is not supported for this route."));
    }

    // -------------------------------------------------------------------------
    // Fallback
    // -------------------------------------------------------------------------

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleUnexpected(Exception ex, HttpServletRequest request) {
        log.error("Unhandled exception on {} {}", request.getMethod(), request.getRequestURI(), ex);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "error");
        body.put("message", "Server Error");
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }
}
