package com.schoolsaavy.common.web.cache;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a {@code GET} endpoint whose response should be cached — the replacement
 * for the {@code api.cache:ttl:300,vary_by_school:true,...} route middleware.
 *
 * <p>The PHP form passes options as a colon-delimited middleware parameter:
 * <pre>{@code
 * Route::middleware('api.cache:ttl:300,vary_by_school:true,vary_by_user:true')
 * }</pre>
 * which becomes:
 * <pre>{@code
 * @ApiCache(ttlSeconds = 300, varyBySchool = true, varyByUser = true)
 * }</pre>
 *
 * <p>Defaults match {@code ApiCacheMiddleware::parseCacheOptions()}.
 *
 * @see ApiCacheInterceptor
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface ApiCache {

    /** {@code ttl} — seconds. PHP default is 300. */
    int ttlSeconds() default 300;

    /** {@code vary_by_user} — PHP default true. */
    boolean varyByUser() default true;

    /** {@code vary_by_school} — PHP default true. */
    boolean varyBySchool() default true;

    /** {@code vary_by_role} — PHP default false. */
    boolean varyByRole() default false;

    /**
     * Invalidation tags. Writes to any listed resource evict every entry carrying
     * that tag.
     *
     * <p>This is the part the source got wrong: {@code Cache::forget("students_*")}
     * has no wildcard support in Laravel and silently does nothing, so cached data
     * went stale for the full TTL after every write (A7 / D-007). Tags make
     * eviction actually work.
     */
    String[] tags() default {};
}
