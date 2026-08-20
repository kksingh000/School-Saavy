package com.schoolsaavy.common.web;

import com.schoolsaavy.common.exception.ApiExceptions;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Drives real HTTP requests through {@link GlobalExceptionHandler} and asserts the
 * exact JSON bodies Laravel produced.
 *
 * <h2>Why this is worth having without a database</h2>
 * Phase 6 of the migration brief is contract fidelity — status codes, property
 * names, error shapes — and until now that rested entirely on <i>reading</i> the
 * PHP source and writing Java to match. Reading is how A64 slipped through.
 *
 * <p>Error responses are the part of the contract most likely to be got wrong and
 * least likely to be noticed: a client branching on {@code error_code} or reading
 * {@code errors.email[0]} breaks silently when the shape shifts, and no happy-path
 * test touches it. Laravel's four coexisting envelope styles make it worse — the
 * same application answers 403 with {@code {status, message}} from one middleware
 * and {@code {success, message}} from another, and both had to be preserved.
 *
 * <p>MockMvc standalone: real dispatch, real content negotiation, real Jackson
 * serialisation, real exception resolution — and no Spring context, no database,
 * no server. The controller below exists only to throw.
 *
 * <p><b>What this does not prove.</b> That the *migrated controllers* throw the
 * right exception in the right circumstance. It pins the translation from exception
 * to wire format, which is the half that is testable here.
 */
class ErrorContractTest {

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ThrowingController())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    /** A payload with two constraints, so multi-error summarising can be checked. */
    record Payload(@NotBlank(message = "The name field is required.") String name,
                   @Size(min = 8, message = "The password must be at least 8 characters.")
                   String password) {
    }

    /** Exists only to throw: each endpoint raises one exception the advice handles. */
    @RestController
    static class ThrowingController {

        @GetMapping("/not-found")
        void notFound() {
            throw new ApiExceptions.ResourceNotFound("Student", 42);
        }

        @GetMapping("/unauthenticated")
        void unauthenticated() {
            throw new ApiExceptions.Unauthenticated();
        }

        @GetMapping("/forbidden")
        void forbidden() {
            throw new ApiExceptions.Forbidden("You do not have access to this school.");
        }

        @GetMapping("/school-deactivated")
        void schoolDeactivated() {
            throw new ApiExceptions.SchoolDeactivated();
        }

        @GetMapping("/business-rule")
        void businessRule() {
            throw new ApiExceptions.BusinessRule(
                    "Cannot delete this class as it is assigned to students");
        }

        @GetMapping("/conflict")
        void conflict() {
            throw new ApiExceptions.BusinessRule("Already enrolled.", HttpStatus.CONFLICT);
        }

        @GetMapping("/rate-limited")
        void rateLimited() {
            throw new ApiExceptions.TooManyRequests("Too many login attempts.");
        }

        @GetMapping("/missing-tenant")
        void missingTenant() {
            throw new ApiExceptions.MissingTenantContext();
        }

        @GetMapping("/integration-failure")
        void integrationFailure() {
            throw new ApiExceptions.IntegrationFailure("FCM", "connection reset", null);
        }

        @GetMapping("/single-validation")
        void singleValidation() {
            throw ApiExceptions.Validation.of("email", "The email field is required.");
        }

        @GetMapping("/multi-validation")
        void multiValidation() {
            Map<String, List<String>> errors = new LinkedHashMap<>();
            errors.put("email", List.of("The email field is required."));
            errors.put("password", List.of("The password field is required.",
                    "The password must be at least 8 characters."));
            throw new ApiExceptions.Validation(errors);
        }

        @GetMapping("/access-denied")
        void accessDenied() {
            throw new AccessDeniedException("nope");
        }

        @GetMapping("/bad-credentials")
        void badCredentials() {
            throw new BadCredentialsException("wrong password");
        }

        @GetMapping("/boom")
        void boom() {
            throw new IllegalStateException("a NullPointerException would be just as good");
        }

        @GetMapping("/constraint-violation")
        void constraintViolation() {
            throw new ConstraintViolationException("invalid", java.util.Set.of());
        }

        @GetMapping("/requires-param")
        void requiresParam(@RequestParam String schoolId) {
        }

        @GetMapping("/typed-param")
        void typedParam(@RequestParam Long id) {
        }

        @GetMapping("/only-get")
        void onlyGet() {
        }

        @PostMapping("/validated")
        void validated(@Valid @RequestBody Payload payload) {
        }

        @GetMapping("/min-param")
        void minParam(@RequestParam @Min(1) int page) {
        }
    }

    // -------------------------------------------------------------------------

    @Nested
    @DisplayName("404 — Laravel's model-not-found message")
    class NotFound {

        @Test
        @DisplayName("carries the message format findOrFail produced")
        void message() throws Exception {
            // Log greps and error-reporting rules key on this exact wording.
            mvc.perform(get("/not-found"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.message")
                            .value("No query results for model [Student] 42"))
                    .andExpect(jsonPath("$.length()").value(1));
        }
    }

    @Nested
    @DisplayName("401 — one key, exactly")
    class Unauthenticated {

        @Test
        @DisplayName("is Laravel's bare Unauthenticated. body")
        void body() throws Exception {
            mvc.perform(get("/unauthenticated"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("Unauthenticated."))
                    .andExpect(jsonPath("$.length()").value(1));
        }

        @Test
        @DisplayName("a Spring Security failure produces the same body")
        void fromSpringSecurity() throws Exception {
            // A client cannot tell whether the token was absent or rejected, and
            // must not be able to.
            mvc.perform(get("/bad-credentials"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.message").value("Unauthenticated."))
                    .andExpect(jsonPath("$.length()").value(1));
        }
    }

    @Nested
    @DisplayName("403 — two different envelopes, both preserved")
    class Forbidden {

        @Test
        @DisplayName("the middleware envelope is status/message")
        void statusEnvelope() throws Exception {
            mvc.perform(get("/forbidden"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value("error"))
                    .andExpect(jsonPath("$.message")
                            .value("You do not have access to this school."))
                    .andExpect(jsonPath("$.error_code").doesNotExist())
                    .andExpect(jsonPath("$.length()").value(2));
        }

        @Test
        @DisplayName("SCHOOL_DEACTIVATED adds the code mobile clients branch on")
        void errorCode() throws Exception {
            // The mobile app shows a specific screen for this code. Renaming it,
            // or dropping it, silently degrades to a generic error.
            mvc.perform(get("/school-deactivated"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.status").value("error"))
                    .andExpect(jsonPath("$.error_code").value("SCHOOL_DEACTIVATED"))
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers
                            .containsString("deactivated")))
                    .andExpect(jsonPath("$.length()").value(3));
        }

        @Test
        @DisplayName("Spring Security's denial uses the success envelope instead")
        void successEnvelope() throws Exception {
            // Deliberately different: the PHP CheckUserType middleware emits
            // {success, message} while CheckSchoolStatus emits {status, message}.
            // Both are live contracts and both are preserved.
            mvc.perform(get("/access-denied"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.message").value("Access denied."))
                    .andExpect(jsonPath("$.status").doesNotExist())
                    .andExpect(jsonPath("$.length()").value(2));
        }
    }

    @Nested
    @DisplayName("422 — Laravel's validation contract")
    class Validation {

        @Test
        @DisplayName("a single error puts that message at the top level")
        void single() throws Exception {
            mvc.perform(get("/single-validation"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.message").value("The email field is required."))
                    .andExpect(jsonPath("$.errors.email[0]")
                            .value("The email field is required."))
                    .andExpect(jsonPath("$.errors.email.length()").value(1));
        }

        @Test
        @DisplayName("several errors summarise as Laravel's '(and N more errors)'")
        void summarised() throws Exception {
            // ValidationException::summarize(). Clients display this string.
            mvc.perform(get("/multi-validation"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.message")
                            .value("The email field is required. (and 2 more errors)"))
                    .andExpect(jsonPath("$.errors.password.length()").value(2));
        }

        @Test
        @DisplayName("errors is always an object, never a list")
        void errorsIsAnObject() throws Exception {
            // A client doing errors.email would break against a JSON array.
            mvc.perform(get("/single-validation"))
                    .andExpect(jsonPath("$.errors").isMap());
        }

        @Test
        @DisplayName("bean validation lands in the same shape")
        void beanValidation() throws Exception {
            mvc.perform(post("/validated")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"\",\"password\":\"short\"}"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errors.name[0]")
                            .value("The name field is required."))
                    .andExpect(jsonPath("$.errors.password[0]")
                            .value("The password must be at least 8 characters."))
                    .andExpect(jsonPath("$.message")
                            .value(org.hamcrest.Matchers.containsString("(and 1 more error)")));
        }

        @Test
        @DisplayName("one extra error says 'error', not 'errors'")
        void singularWording() throws Exception {
            // Laravel pluralises; so does this. Small, but it is user-visible text.
            mvc.perform(post("/validated")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"\",\"password\":\"short\"}"))
                    .andExpect(jsonPath("$.message")
                            .value(org.hamcrest.Matchers.endsWith("(and 1 more error)")));
        }

        @Test
        @DisplayName("a missing query parameter is a 422, not a 400")
        void missingParam() throws Exception {
            // Spring's default is 400. Laravel validates and returns 422, so the
            // handler has to override it — a client checking for 422 would break.
            mvc.perform(get("/requires-param"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errors.schoolId[0]")
                            .value("The schoolId field is required."));
        }

        @Test
        @DisplayName("an unparseable parameter is a 422 too")
        void typeMismatch() throws Exception {
            mvc.perform(get("/typed-param").param("id", "not-a-number"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errors.id[0]").value("The id field is invalid."));
        }

        @Test
        @DisplayName("malformed JSON is a 422 with an empty errors object")
        void malformedBody() throws Exception {
            // Laravel treats an unparseable body as an empty payload, so every
            // required rule fires. One explicit message is clearer and still 422 —
            // the status is what clients branch on.
            mvc.perform(post("/validated")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{not json"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.message")
                            .value("The request body is malformed or missing."))
                    .andExpect(jsonPath("$.errors").isMap());
        }

        @Test
        @DisplayName("a violated method-level constraint is a 422")
        void constraintViolation() throws Exception {
            mvc.perform(get("/constraint-violation"))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.errors").isMap());
        }
    }

    @Nested
    @DisplayName("Business rules and upstream failures")
    class BusinessRules {

        @Test
        @DisplayName("a violated domain invariant is a 400 with the status envelope")
        void badRequest() throws Exception {
            mvc.perform(get("/business-rule"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value("error"))
                    .andExpect(jsonPath("$.message")
                            .value("Cannot delete this class as it is assigned to students"));
        }

        @Test
        @DisplayName("an explicit status is honoured")
        void conflict() throws Exception {
            mvc.perform(get("/conflict"))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value("Already enrolled."));
        }

        @Test
        @DisplayName("rate limiting is 429 with a machine-readable code")
        void rateLimited() throws Exception {
            mvc.perform(get("/rate-limited"))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.error_code").value("TOO_MANY_REQUESTS"))
                    .andExpect(jsonPath("$.message").value("Too many login attempts."));
        }

        @Test
        @DisplayName("missing tenant context fails loudly as a 500")
        void missingTenant() throws Exception {
            // The PHP source silently produced a cross-tenant query here. Failing
            // is the deliberate deviation — see MIGRATION-ANALYSIS.md §5.4.
            mvc.perform(get("/missing-tenant"))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.error_code").value("MISSING_TENANT_CONTEXT"));
        }

        @Test
        @DisplayName("an upstream failure is 502, not 500")
        void integrationFailure() throws Exception {
            // A failed FCM push is not the API's fault, and a client retrying a
            // 502 is behaving correctly where retrying a 500 may not be.
            mvc.perform(get("/integration-failure"))
                    .andExpect(status().isBadGateway())
                    .andExpect(jsonPath("$.error_code").value("INTEGRATION_FAILURE"))
                    .andExpect(jsonPath("$.message")
                            .value(org.hamcrest.Matchers.containsString("FCM")));
        }
    }

    @Nested
    @DisplayName("The fallback must not leak")
    class Fallback {

        @Test
        @DisplayName("an unexpected exception is a generic 500")
        void generic() throws Exception {
            mvc.perform(get("/boom"))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.status").value("error"))
                    .andExpect(jsonPath("$.message").value("Server Error"));
        }

        @Test
        @DisplayName("it exposes neither the exception message nor a stack trace")
        void noLeak() throws Exception {
            // The message is logged, never returned. An internal message can name
            // tables, columns, ids, or a file path on the server.
            mvc.perform(get("/boom"))
                    .andExpect(jsonPath("$.message")
                            .value(org.hamcrest.Matchers.not(org.hamcrest.Matchers
                                    .containsString("NullPointerException"))))
                    .andExpect(jsonPath("$.trace").doesNotExist())
                    .andExpect(jsonPath("$.exception").doesNotExist())
                    .andExpect(jsonPath("$.file").doesNotExist())
                    .andExpect(jsonPath("$.line").doesNotExist())
                    .andExpect(jsonPath("$.length()").value(2));
        }
    }

    @Nested
    @DisplayName("Routing")
    class Routing {

        @Test
        @DisplayName("the wrong method is 405 with Laravel's wording")
        void methodNotAllowed() throws Exception {
            mvc.perform(post("/only-get"))
                    .andExpect(status().isMethodNotAllowed())
                    .andExpect(jsonPath("$.message")
                            .value("The POST method is not supported for this route."));
        }
    }

    @Nested
    @DisplayName("Every error body is JSON")
    class ContentType {

        @Test
        @DisplayName("a 500 is still application/json")
        void jsonOnError() throws Exception {
            // A headless API that answers an error with an HTML page breaks every
            // client's parser at exactly the moment it is trying to report a problem.
            mvc.perform(get("/boom"))
                    .andExpect(status().isInternalServerError())
                    .andExpect(result -> org.assertj.core.api.Assertions
                            .assertThat(result.getResponse().getContentType())
                            .startsWith(MediaType.APPLICATION_JSON_VALUE));
        }

        @Test
        @DisplayName("a 422 is application/json")
        void jsonOnValidation() throws Exception {
            mvc.perform(get("/single-validation"))
                    .andExpect(result -> org.assertj.core.api.Assertions
                            .assertThat(result.getResponse().getContentType())
                            .startsWith(MediaType.APPLICATION_JSON_VALUE));
        }
    }
}
