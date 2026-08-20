package com.schoolsaavy.common.web.cache;

import com.schoolsaavy.common.config.ApiCacheProperties;
import com.schoolsaavy.common.config.JacksonConfig;
import com.schoolsaavy.common.tenancy.TenantContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

/**
 * Serves and populates the API response cache — the replacement for
 * {@code ApiCacheMiddleware}.
 *
 * <p>Endpoints opt in with {@link ApiCache}. Behaviour carried over from the source:
 * <ul>
 *   <li>only {@code GET} requests are cached;</li>
 *   <li>only 2xx JSON responses are stored;</li>
 *   <li>the debug headers {@code X-Cache-Status}, {@code X-Cache-Key} and
 *       {@code X-Cached-At} are emitted (CORS-exposed in {@code WebConfig}).</li>
 * </ul>
 *
 * <p><b>One source behaviour deliberately dropped.</b> {@code shouldCacheResponse()}
 * refuses to cache when {@code $data['data']} is empty:
 * <pre>{@code if (empty($data) || (isset($data['data']) && empty($data['data']))) return false;}</pre>
 * That means a legitimately empty collection — a school with no students yet — is
 * re-queried on <em>every</em> request and never cached. Since an empty result is
 * a perfectly valid thing to cache, and the check exists to dodge the stale-data
 * problem that D-007 actually fixes, it is not reproduced. Noted here because it
 * changes cache-hit behaviour, though not response bodies.
 *
 * <p>A caching failure never fails the request: on any Redis error the interceptor
 * falls through to the live handler.
 */
@Component
public class ApiCacheInterceptor implements HandlerInterceptor {

    private static final String HEADER_STATUS = "X-Cache-Status";
    private static final String HEADER_KEY = "X-Cache-Key";
    private static final String HEADER_CACHED_AT = "X-Cached-At";

    private static final String STATUS_HIT = "HIT";
    private static final String STATUS_MISS = "MISS";

    /** Carries the resolved config from preHandle to the response wrapper. */
    static final String ATTR_CONFIG = ApiCacheInterceptor.class.getName() + ".config";
    static final String ATTR_KEY = ApiCacheInterceptor.class.getName() + ".key";

    private final ApiCacheStore store;
    private final ApiCacheKeyBuilder keyBuilder;
    private final ApiCacheProperties properties;

    public ApiCacheInterceptor(ApiCacheStore store,
                               ApiCacheKeyBuilder keyBuilder,
                               ApiCacheProperties properties) {
        this.store = store;
        this.keyBuilder = keyBuilder;
        this.properties = properties;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if (!store.isEnabled() || !"GET".equals(request.getMethod())) {
            return true;
        }
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            return true;
        }

        ApiCache config = handlerMethod.getMethodAnnotation(ApiCache.class);
        if (config == null) {
            return true;    // endpoint has not opted in
        }

        String key = keyBuilder.build(request, config);
        String cached = store.get(key);

        if (cached != null) {
            writeHit(response, key, cached);
            return false;   // short-circuit: do not invoke the handler
        }

        // Stash for the response-capturing filter, which stores the body once the
        // handler has produced it.
        request.setAttribute(ATTR_CONFIG, config);
        request.setAttribute(ATTR_KEY, key);

        if (properties.emitDebugHeaders()) {
            response.setHeader(HEADER_STATUS, STATUS_MISS);
            response.setHeader(HEADER_KEY, key);
        }
        return true;
    }

    /** Writes a cached body straight to the response. */
    private void writeHit(HttpServletResponse response, String key, String body) throws IOException {
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");

        if (properties.emitDebugHeaders()) {
            response.setHeader(HEADER_STATUS, STATUS_HIT);
            response.setHeader(HEADER_KEY, key);
            response.setHeader(HEADER_CACHED_AT,
                    JacksonConfig.LARAVEL_TIMESTAMP.format(Instant.now().atOffset(ZoneOffset.UTC)));
        }

        response.getWriter().write(body);
        response.getWriter().flush();
    }

    /**
     * Stores a freshly produced response body.
     *
     * <p>Called by {@link ApiCacheResponseFilter}, which owns the buffering — an
     * interceptor cannot read a response body that has already been written.
     */
    void storeIfEligible(HttpServletRequest request, int status, String body) {
        Object config = request.getAttribute(ATTR_CONFIG);
        Object key = request.getAttribute(ATTR_KEY);

        if (!(config instanceof ApiCache cacheConfig) || !(key instanceof String cacheKey)) {
            return;
        }
        if (status < 200 || status >= 300 || body == null || body.isBlank()) {
            return;
        }

        store.put(cacheKey, body,
                Duration.ofSeconds(cacheConfig.ttlSeconds()),
                cacheConfig.tags(),
                TenantContext.schoolId());
    }
}
