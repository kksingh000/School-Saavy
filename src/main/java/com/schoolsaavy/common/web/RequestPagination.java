package com.schoolsaavy.common.web;

import jakarta.servlet.http.HttpServletRequest;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The two things every paginated endpoint needs to build Laravel's paginator
 * links: the request's own URL, and its query string minus {@code page}.
 *
 * <p>Laravel's {@code LengthAwarePaginator} takes these from the current request
 * via {@code Paginator::resolveCurrentPath()} and {@code $request->query()}, so
 * every {@code first_page_url} / {@code next_page_url} it emits carries the
 * caller's filters forward. {@link LaravelPage} reproduces that, and needs both
 * values handed to it.
 *
 * <p>Extracted because the same pair of private helpers had been copied into four
 * controllers verbatim, and each new paginated endpoint was copying them again.
 */
public final class RequestPagination {

    /** Laravel's {@code $request->query('per_page', 15)} default. */
    public static final int DEFAULT_PER_PAGE = 15;

    private RequestPagination() {
    }

    /**
     * The absolute URL of the current request, without its query string.
     *
     * <p>{@code getRequestURL} is null only outside a servlet request; the URI is
     * a usable relative fallback rather than a reason to fail the response.
     */
    public static String requestUrl(HttpServletRequest request) {
        StringBuffer url = request.getRequestURL();
        return url == null ? request.getRequestURI() : url.toString();
    }

    /**
     * The request's query parameters, minus {@code page}.
     *
     * <p>{@code page} is dropped because the paginator supplies its own value per
     * link; leaving it in would pin every link to the current page.
     *
     * <p>Only the first value of a repeated parameter is kept, matching PHP's
     * query parsing, and insertion order is preserved so generated links are
     * byte-stable across calls.
     */
    public static Map<String, String> queryParams(HttpServletRequest request) {
        Map<String, String> params = new LinkedHashMap<>();
        request.getParameterMap().forEach((key, values) -> {
            if (!"page".equals(key) && values != null && values.length > 0) {
                params.put(key, values[0]);
            }
        });
        return params;
    }
}
