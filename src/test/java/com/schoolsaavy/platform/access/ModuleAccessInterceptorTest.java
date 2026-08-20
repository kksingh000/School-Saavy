package com.schoolsaavy.platform.access;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.platform.repository.SchoolModuleRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.method.HandlerMethod;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pins the module subscription gate.
 *
 * <p>The refusal body is part of the published contract — clients switch on its
 * {@code code} field to show an upgrade prompt — so the assertions here are on the
 * exact JSON, not merely on the status code.
 */
class ModuleAccessInterceptorTest {

    private SchoolModuleRepository repository;
    private ModuleAccessInterceptor interceptor;
    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        repository = mock(SchoolModuleRepository.class);
        interceptor = new ModuleAccessInterceptor(repository, new ObjectMapper());
        response = new MockHttpServletResponse();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private void boundToSchool(long schoolId) {
        TenantContext.set(new TenantContext.Scope(schoolId, null, null, null));
    }

    // --- handlers under test -------------------------------------------------

    @RequireModule("fee-management")
    static class GuardedController {
        public void guardedByClass() {
        }

        @RequireModule("assessments")
        public void guardedByMethod() {
        }
    }

    static class OpenController {
        public void ungated() {
        }
    }

    private HandlerMethod handler(Class<?> type, String method) throws Exception {
        Method m = type.getDeclaredMethod(method);
        return new HandlerMethod(type.getDeclaredConstructor().newInstance(), m);
    }

    private boolean run(HandlerMethod handler) throws Exception {
        return interceptor.preHandle(new MockHttpServletRequest(), response, handler);
    }

    // --- tests ---------------------------------------------------------------

    @Nested
    @DisplayName("Gating")
    class Gating {

        @Test
        @DisplayName("an active subscription lets the request through")
        void allowsSubscribed() throws Exception {
            boundToSchool(7L);
            when(repository.hasActiveModule(7L, "fee-management")).thenReturn(true);

            assertThat(run(handler(GuardedController.class, "guardedByClass"))).isTrue();
            assertThat(response.getStatus()).isEqualTo(200);
        }

        @Test
        @DisplayName("no subscription is refused with 403")
        void refusesUnsubscribed() throws Exception {
            boundToSchool(7L);
            when(repository.hasActiveModule(7L, "fee-management")).thenReturn(false);

            assertThat(run(handler(GuardedController.class, "guardedByClass"))).isFalse();
            assertThat(response.getStatus()).isEqualTo(403);
        }

        @Test
        @DisplayName("an unannotated handler is never gated and costs no query")
        void ignoresUnannotated() throws Exception {
            boundToSchool(7L);

            assertThat(run(handler(OpenController.class, "ungated"))).isTrue();
            verify(repository, never()).hasActiveModule(org.mockito.ArgumentMatchers.anyLong(),
                    org.mockito.ArgumentMatchers.anyString());
        }

        @Test
        @DisplayName("a method annotation overrides the class annotation")
        void methodWinsOverClass() throws Exception {
            boundToSchool(7L);
            when(repository.hasActiveModule(7L, "assessments")).thenReturn(true);

            assertThat(run(handler(GuardedController.class, "guardedByMethod"))).isTrue();
            // The class-level module is never consulted for this handler.
            verify(repository, never()).hasActiveModule(7L, "fee-management");
        }

        @Test
        @DisplayName("no school on the principal is refused with 403, not 401")
        void noSchoolIsForbidden() throws Exception {
            // TenantContext left unbound — the source's `!$school` branch.
            assertThat(run(handler(GuardedController.class, "guardedByClass"))).isFalse();
            assertThat(response.getStatus())
                    .as("the source returns moduleAccessDenied() here, not an auth error")
                    .isEqualTo(403);
        }

        @Test
        @DisplayName("a non-handler object passes straight through")
        void ignoresNonHandlers() throws Exception {
            assertThat(interceptor.preHandle(
                    new MockHttpServletRequest(), response, new Object())).isTrue();
        }
    }

    @Nested
    @DisplayName("Refusal body")
    class RefusalBody {

        @Test
        @DisplayName("carries status, message and the MODULE_ACCESS_DENIED code")
        void exactShape() throws Exception {
            boundToSchool(7L);
            when(repository.hasActiveModule(7L, "fee-management")).thenReturn(false);

            run(handler(GuardedController.class, "guardedByClass"));

            JsonNode body = new ObjectMapper().readTree(response.getContentAsString());
            assertThat(body.get("status").asText()).isEqualTo("error");
            assertThat(body.get("message").asText())
                    .isEqualTo("Module not activated for your school. Please contact administration.");
            assertThat(body.get("code").asText())
                    .as("clients switch on this code to show an upgrade prompt")
                    .isEqualTo("MODULE_ACCESS_DENIED");
        }

        @Test
        @DisplayName("has exactly three keys — no data key is added")
        void noExtraKeys() throws Exception {
            boundToSchool(7L);
            when(repository.hasActiveModule(7L, "fee-management")).thenReturn(false);

            run(handler(GuardedController.class, "guardedByClass"));

            JsonNode body = new ObjectMapper().readTree(response.getContentAsString());
            assertThat(body.size())
                    .as("this error does not use the standard envelope")
                    .isEqualTo(3);
        }

        @Test
        @DisplayName("is served as JSON")
        void contentType() throws Exception {
            boundToSchool(7L);
            when(repository.hasActiveModule(7L, "fee-management")).thenReturn(false);

            run(handler(GuardedController.class, "guardedByClass"));

            assertThat(response.getContentType()).contains("application/json");
        }
    }
}
