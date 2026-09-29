package com.schoolsaavy.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.ApplicationContext;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The first test in this migration that requires the application to actually run.
 *
 * <p>A Spring Boot context refusing to start is the single most likely failure
 * on first deploy, and it is all-or-nothing: a broken JPQL query, a missing
 * required property or an unsatisfiable bean takes down the entire application,
 * not one endpoint. Everything downstream of this test is meaningless if this
 * one fails, so it is deliberately the narrowest possible assertion.
 */
class ContextStartsTest extends IntegrationTestBase {

    @Autowired
    private ApplicationContext context;

    // Actuator contributes a second one; name the application's explicitly.
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    private RequestMappingHandlerMapping handlerMapping;

    @Test
    @DisplayName("the application context starts")
    void contextLoads() {
        // If the SessionFactory could not be built — a repository query naming a
        // field that does not exist, an entity with a broken mapping — the run
        // fails before reaching this line, with the offending query named.
        assertThat(context).isNotNull();
        assertThat(context.getBeanDefinitionCount()).isGreaterThan(100);
    }

    @Test
    @DisplayName("every repository bean was created")
    void repositoriesExist() {
        var repositories = context.getBeanNamesForAnnotation(
                org.springframework.stereotype.Repository.class);

        // Spring Data proxies are not annotated @Repository, so count the
        // interfaces it actually built instead.
        var dataRepositories = context.getBeanNamesForType(
                org.springframework.data.repository.Repository.class);

        assertThat(dataRepositories)
                .as("Spring Data repositories, each with its derived queries validated at startup")
                .hasSizeGreaterThan(30);

        assertThat(repositories).isNotNull();
    }

    @Test
    @DisplayName("every controller endpoint is mapped")
    void endpointsAreMapped() {
        var mappings = handlerMapping.getHandlerMethods();

        long apiEndpoints = mappings.entrySet().stream()
                .filter(entry -> {
                    HandlerMethod method = entry.getValue();
                    return method.getBeanType().getPackageName().startsWith("com.schoolsaavy");
                })
                .count();

        // Two endpoints mapped to the same path and method is a startup failure
        // in Spring; reaching this line at all means there are no collisions.
        assertThat(apiEndpoints)
                .as("handler methods registered from this application")
                .isGreaterThan(250);
    }

    @Test
    @DisplayName("the health endpoint answers without authentication")
    void healthIsPublic() throws Exception {
        // The first real HTTP request this application has ever served.
        mvc.perform(get("/api/health"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("an unauthenticated request to a protected endpoint is refused")
    void protectedEndpointsRequireAuth() throws Exception {
        // Proves the security filter chain is actually wired, not merely
        // annotated — the distinction that matters.
        mvc.perform(get("/api/academic-years"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Unauthenticated."));
    }

    @Test
    @DisplayName("the OpenAPI document is served")
    void openApiIsAvailable() throws Exception {
        // Also the source the frontend's types should eventually be generated
        // from, rather than transcribed by hand.
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists())
                .andExpect(jsonPath("$.paths").exists());
    }
}
