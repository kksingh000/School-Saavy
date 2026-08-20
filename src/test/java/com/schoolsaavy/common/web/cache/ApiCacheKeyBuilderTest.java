package com.schoolsaavy.common.web.cache;

import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.identity.domain.UserType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.lang.annotation.Annotation;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the response-cache key shape, which determines who can see whose cached
 * data. A key that omits the school or user discriminator would leak one
 * tenant's response to another.
 */
class ApiCacheKeyBuilderTest {

    private final ApiCacheKeyBuilder builder = new ApiCacheKeyBuilder();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    /** Builds an {@link ApiCache} instance without needing an annotated method. */
    private static ApiCache config(boolean varyByUser, boolean varyBySchool, boolean varyByRole) {
        return new ApiCache() {
            @Override public Class<? extends Annotation> annotationType() { return ApiCache.class; }
            @Override public int ttlSeconds() { return 300; }
            @Override public boolean varyByUser() { return varyByUser; }
            @Override public boolean varyBySchool() { return varyBySchool; }
            @Override public boolean varyByRole() { return varyByRole; }
            @Override public String[] tags() { return new String[0]; }
        };
    }

    private static void authenticateAs(Long userId, Long schoolId, UserType type) {
        AuthenticatedUser principal = new AuthenticatedUser(
                userId, "Test", "t@example.test", type, true, 1L, schoolId, null, null);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    private static MockHttpServletRequest get(String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.setServerName("api.schoolsaavy.test");
        request.setScheme("https");
        request.setServerPort(443);
        return request;
    }

    @Test
    @DisplayName("key starts with the api_cache prefix and carries the method")
    void keyShape() {
        authenticateAs(7L, 3L, UserType.SCHOOL_ADMIN);

        String key = builder.build(get("/api/students"), config(true, true, false));

        assertThat(key).startsWith("api_cache:");
        assertThat(key).contains(":GET");
        assertThat(key).contains(":user_7");
        assertThat(key).contains(":school_3");
    }

    @Test
    @DisplayName("two schools never share a cache entry")
    void schoolsAreIsolated() {
        var cfg = config(false, true, false);

        authenticateAs(7L, 3L, UserType.SCHOOL_ADMIN);
        String schoolThree = builder.build(get("/api/students"), cfg);

        SecurityContextHolder.clearContext();
        authenticateAs(9L, 4L, UserType.SCHOOL_ADMIN);
        String schoolFour = builder.build(get("/api/students"), cfg);

        assertThat(schoolThree)
                .as("a shared key here would leak one tenant's data to another")
                .isNotEqualTo(schoolFour);
    }

    @Test
    @DisplayName("two users in the same school share a key only when varyByUser is off")
    void userDiscriminator() {
        authenticateAs(7L, 3L, UserType.TEACHER);
        String userSeven = builder.build(get("/api/classes"), config(true, true, false));

        SecurityContextHolder.clearContext();
        authenticateAs(8L, 3L, UserType.TEACHER);
        String userEight = builder.build(get("/api/classes"), config(true, true, false));

        assertThat(userSeven).isNotEqualTo(userEight);

        // With varyByUser off, the same school shares one entry.
        SecurityContextHolder.clearContext();
        authenticateAs(7L, 3L, UserType.TEACHER);
        String sharedA = builder.build(get("/api/classes"), config(false, true, false));

        SecurityContextHolder.clearContext();
        authenticateAs(8L, 3L, UserType.TEACHER);
        String sharedB = builder.build(get("/api/classes"), config(false, true, false));

        assertThat(sharedA).isEqualTo(sharedB);
    }

    @Test
    @DisplayName("query parameter order does not change the key")
    void parameterOrderIsIrrelevant() {
        authenticateAs(7L, 3L, UserType.SCHOOL_ADMIN);
        var cfg = config(true, true, false);

        MockHttpServletRequest first = get("/api/students");
        first.setParameter("class_id", "5");
        first.setParameter("search", "amit");

        MockHttpServletRequest second = get("/api/students");
        second.setParameter("search", "amit");
        second.setParameter("class_id", "5");

        assertThat(builder.build(first, cfg)).isEqualTo(builder.build(second, cfg));
    }

    @Test
    @DisplayName("different query values produce different keys")
    void parameterValuesMatter() {
        authenticateAs(7L, 3L, UserType.SCHOOL_ADMIN);
        var cfg = config(true, true, false);

        MockHttpServletRequest first = get("/api/students");
        first.setParameter("class_id", "5");

        MockHttpServletRequest second = get("/api/students");
        second.setParameter("class_id", "6");

        assertThat(builder.build(first, cfg)).isNotEqualTo(builder.build(second, cfg));
    }

    @Test
    @DisplayName("cache-buster parameters are excluded, so they do not fragment the cache")
    void cacheBustersIgnored() {
        authenticateAs(7L, 3L, UserType.SCHOOL_ADMIN);
        var cfg = config(true, true, false);

        String plain = builder.build(get("/api/students"), cfg);

        MockHttpServletRequest busted = get("/api/students");
        busted.setParameter("_", "1699999999");     // jQuery's cache-buster
        busted.setParameter("timestamp", "123");
        busted.setParameter("cache_bust", "x");
        busted.setParameter("v", "2");

        assertThat(builder.build(busted, cfg)).isEqualTo(plain);
    }

    @Test
    @DisplayName("an anonymous request omits the user and school discriminators")
    void anonymousRequest() {
        String key = builder.build(get("/api/modules/pricing"), config(true, true, true));

        assertThat(key).doesNotContain(":user_");
        assertThat(key).doesNotContain(":school_");
        assertThat(key).doesNotContain(":role_");
    }

    @Test
    @DisplayName("varyByRole adds the role, letting one school cache per user type")
    void roleDiscriminator() {
        authenticateAs(7L, 3L, UserType.TEACHER);
        String teacher = builder.build(get("/api/dashboard"), config(false, true, true));

        SecurityContextHolder.clearContext();
        authenticateAs(8L, 3L, UserType.SCHOOL_ADMIN);
        String admin = builder.build(get("/api/dashboard"), config(false, true, true));

        assertThat(teacher).contains(":role_teacher");
        assertThat(admin).contains(":role_school_admin");
        assertThat(teacher).isNotEqualTo(admin);
    }
}
