package com.schoolsaavy.common.exception;

import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.Map;

/**
 * Application exception hierarchy, shaped to reproduce the HTTP statuses and
 * bodies the Laravel application returns.
 *
 * <p>Grouped as nested types so that call sites read as
 * {@code throw new ApiExceptions.ResourceNotFound("Student", id)}.
 */
public final class ApiExceptions {

    private ApiExceptions() {
    }

    /** Base type carrying the status and optional machine-readable error code. */
    public static class ApiException extends RuntimeException {
        private final HttpStatus status;
        private final String errorCode;

        public ApiException(String message, HttpStatus status, String errorCode) {
            super(message);
            this.status = status;
            this.errorCode = errorCode;
        }

        public ApiException(String message, HttpStatus status) {
            this(message, status, null);
        }

        public HttpStatus getStatus() {
            return status;
        }

        public String getErrorCode() {
            return errorCode;
        }
    }

    /**
     * 404. Laravel raises {@code ModelNotFoundException} from {@code findOrFail};
     * the message format mirrors Laravel's so log greps keep working.
     */
    public static class ResourceNotFound extends ApiException {
        public ResourceNotFound(String resource, Object id) {
            super("No query results for model [" + resource + "] " + id, HttpStatus.NOT_FOUND);
        }

        public ResourceNotFound(String message) {
            super(message, HttpStatus.NOT_FOUND);
        }
    }

    /**
     * 422 with Laravel's {@code {"message": ..., "errors": {...}}} body.
     *
     * <p>Mirrors {@code ValidationException::withMessages()}, which several
     * services (notably {@code AuthService}) throw directly rather than relying
     * on a FormRequest.
     */
    public static class Validation extends ApiException {
        private final Map<String, List<String>> errors;

        public Validation(Map<String, List<String>> errors) {
            super(summarize(errors), HttpStatus.UNPROCESSABLE_ENTITY);
            this.errors = errors;
        }

        public static Validation of(String field, String message) {
            return new Validation(Map.of(field, List.of(message)));
        }

        public Map<String, List<String>> getErrors() {
            return errors;
        }

        /**
         * Reproduces {@code ValidationException::summarize()} — the first message,
         * followed by " (and N more error[s])" when there are others.
         */
        private static String summarize(Map<String, List<String>> errors) {
            List<String> all = errors.values().stream().flatMap(List::stream).toList();
            if (all.isEmpty()) {
                return "The given data was invalid.";
            }
            String first = all.get(0);
            int remaining = all.size() - 1;
            if (remaining == 0) {
                return first;
            }
            return first + " (and " + remaining + " more " + (remaining == 1 ? "error" : "errors") + ")";
        }
    }

    /** 401. */
    public static class Unauthenticated extends ApiException {
        public Unauthenticated(String message) {
            super(message, HttpStatus.UNAUTHORIZED);
        }

        public Unauthenticated() {
            this("Unauthenticated.");
        }
    }

    /** 403. */
    public static class Forbidden extends ApiException {
        public Forbidden(String message) {
            super(message, HttpStatus.FORBIDDEN);
        }

        public Forbidden(String message, String errorCode) {
            super(message, HttpStatus.FORBIDDEN, errorCode);
        }
    }

    /**
     * 403 with {@code error_code: SCHOOL_DEACTIVATED} — the exact contract the
     * PHP {@code CheckSchoolStatus} middleware emits, which mobile clients
     * branch on to show a specific screen.
     */
    public static class SchoolDeactivated extends Forbidden {
        public SchoolDeactivated() {
            super("Your school has been deactivated. Please contact the administration for assistance.",
                    "SCHOOL_DEACTIVATED");
        }
    }

    /**
     * 400/409 for violated domain invariants — the many
     * {@code throw new \Exception('Cannot delete ... as it is assigned to students')}
     * sites in the PHP services.
     */
    public static class BusinessRule extends ApiException {
        public BusinessRule(String message) {
            super(message, HttpStatus.BAD_REQUEST);
        }

        public BusinessRule(String message, HttpStatus status) {
            super(message, status);
        }
    }

    /**
     * 500 — raised when tenant context is required but absent. In the PHP source
     * this condition silently produced a cross-tenant query
     * (see MIGRATION-ANALYSIS.md §5.4); here it fails loudly.
     */
    public static class MissingTenantContext extends ApiException {
        public MissingTenantContext() {
            super("No school context is available for the current request.",
                    HttpStatus.INTERNAL_SERVER_ERROR, "MISSING_TENANT_CONTEXT");
        }
    }

    /** 502 — an upstream integration (FCM, S3, media server) failed. */
    public static class IntegrationFailure extends ApiException {
        public IntegrationFailure(String integration, String message, Throwable cause) {
            super(integration + " request failed: " + message, HttpStatus.BAD_GATEWAY, "INTEGRATION_FAILURE");
            if (cause != null) {
                initCause(cause);
            }
        }
    }

    /** 429 — rate limiting (absent in the PHP source; see A12). */
    public static class TooManyRequests extends ApiException {
        public TooManyRequests(String message) {
            super(message, HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS");
        }
    }
}
