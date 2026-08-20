package com.schoolsaavy.common.web.cache;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Buffers {@code GET} responses so {@link ApiCacheInterceptor} can store the body.
 *
 * <p>A {@code HandlerInterceptor} alone cannot do this: by the time
 * {@code afterCompletion} runs, the body has already been written to the client
 * and is no longer readable. Wrapping the response is the standard way round it.
 *
 * <p>Scoped tightly to keep the copy off the hot path:
 * <ul>
 *   <li>{@code GET} requests only;</li>
 *   <li>only under {@code /api/}, so actuator and Swagger are untouched;</li>
 *   <li>only when caching is enabled at all.</li>
 * </ul>
 * Everything else passes straight through unwrapped.
 *
 * <p>Ordered after Spring Security so the principal is resolved before the
 * interceptor builds a user- or school-scoped cache key.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 100)
public class ApiCacheResponseFilter extends OncePerRequestFilter {

    private final ApiCacheInterceptor cacheInterceptor;
    private final ApiCacheStore store;

    public ApiCacheResponseFilter(ApiCacheInterceptor cacheInterceptor, ApiCacheStore store) {
        this.cacheInterceptor = cacheInterceptor;
        this.store = store;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !store.isEnabled()
                || !"GET".equals(request.getMethod())
                || !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        ContentCachingResponseWrapper wrapper = new ContentCachingResponseWrapper(response);
        try {
            filterChain.doFilter(request, wrapper);

            // Only read the buffer when the interceptor actually marked this
            // request cacheable, so non-annotated endpoints cost nothing extra.
            if (request.getAttribute(ApiCacheInterceptor.ATTR_KEY) != null) {
                String body = new String(wrapper.getContentAsByteArray(), StandardCharsets.UTF_8);
                cacheInterceptor.storeIfEligible(request, wrapper.getStatus(), body);
            }
        } finally {
            // Must always run, or the buffered body never reaches the client.
            wrapper.copyBodyToResponse();
        }
    }
}
