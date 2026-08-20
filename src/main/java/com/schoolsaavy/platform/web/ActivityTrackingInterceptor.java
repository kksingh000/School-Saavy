package com.schoolsaavy.platform.web;

import com.schoolsaavy.platform.service.ActivityLogger;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.List;
import java.util.Set;

/**
 * Writes an audit entry for every successful state-changing request — the
 * replacement for the {@code track.activity} middleware, which the source appends
 * to <em>all</em> API routes.
 *
 * <p>Logic reproduced from {@code TrackActivity}:
 * <ul>
 *   <li>only authenticated requests are logged;</li>
 *   <li>only {@code POST}/{@code PUT}/{@code PATCH}/{@code DELETE};</li>
 *   <li>only 2xx responses — a rejected write leaves no trace;</li>
 *   <li>five path fragments are skipped outright.</li>
 * </ul>
 *
 * <p>The module name is the second path segment with {@code -}/{@code _} replaced
 * by spaces and title-cased, so {@code api/school-settings/x} becomes
 * {@code "School Settings"}.
 */
@Component
public class ActivityTrackingInterceptor implements HandlerInterceptor {

    /** Request attribute carrying the start timestamp across the handler. */
    private static final String START_TIME = ActivityTrackingInterceptor.class.getName() + ".start";

    /** Methods considered state-changing. */
    private static final Set<String> TRACKED_METHODS = Set.of("POST", "PUT", "PATCH", "DELETE");

    /**
     * Substrings that suppress logging, verbatim from {@code shouldSkip()}.
     *
     * <p>Matched with {@code str_contains} against the path, so these are
     * fragments rather than prefixes — {@code api/dashboard} also suppresses
     * {@code api/dashboard/fee-analytics}.
     */
    private static final List<String> SKIP_FRAGMENTS = List.of(
            "api/activity-logs",    // avoids the audit log auditing its own reads
            "sanctum/",
            "api/csrf-cookie",
            "api/dashboard",
            "api/statistics");

    private final ActivityLogger activityLogger;

    public ActivityTrackingInterceptor(ActivityLogger activityLogger) {
        this.activityLogger = activityLogger;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        request.setAttribute(START_TIME, System.nanoTime());
        return true;
    }

    /**
     * Runs after the response is committed.
     *
     * <p>{@code afterCompletion} rather than {@code postHandle} so the final status
     * code is visible even when an exception handler produced the response.
     */
    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        String method = request.getMethod();
        if (!TRACKED_METHODS.contains(method)) {
            return;
        }

        int status = response.getStatus();
        if (status < 200 || status >= 300) {
            return;
        }

        // Laravel's $request->path() has no leading slash; match that before
        // testing the skip fragments, which are written without one.
        String path = stripLeadingSlash(request.getRequestURI());
        if (shouldSkip(path)) {
            return;
        }

        Object start = request.getAttribute(START_TIME);
        Integer responseTimeMs = start instanceof Long startNanos
                ? (int) ((System.nanoTime() - startNanos) / 1_000_000L)
                : null;

        activityLogger.logRequest(
                actionFor(method),
                moduleFor(path),
                descriptionFor(method, moduleFor(path)),
                method,
                path,
                status,
                responseTimeMs,
                request);
    }

    static boolean shouldSkip(String path) {
        return SKIP_FRAGMENTS.stream().anyMatch(path::contains);
    }

    /**
     * Second path segment, humanised.
     *
     * <p>{@code api/school-settings/general} -> {@code "School Settings"}.
     * Falls back to {@code "System"} when there is no second segment.
     */
    static String moduleFor(String path) {
        String[] parts = path.split("/");
        if (parts.length < 2 || parts[1].isEmpty()) {
            return "System";
        }
        return titleCase(parts[1].replace('-', ' ').replace('_', ' '));
    }

    static String actionFor(String method) {
        return switch (method) {
            case "POST" -> "create";
            case "PUT", "PATCH" -> "update";
            case "DELETE" -> "delete";
            default -> "action";
        };
    }

    static String descriptionFor(String method, String module) {
        String verb = switch (method) {
            case "POST" -> "Created";
            case "PUT", "PATCH" -> "Updated";
            case "DELETE" -> "Deleted";
            default -> "Modified";
        };
        return verb + " " + module;
    }

    /** PHP's {@code ucwords}: capitalise the first letter of each space-separated word. */
    private static String titleCase(String value) {
        String[] words = value.split(" ");
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < words.length; i++) {
            if (i > 0) {
                sb.append(' ');
            }
            if (!words[i].isEmpty()) {
                sb.append(Character.toUpperCase(words[i].charAt(0)))
                        // ucwords leaves the remainder untouched rather than
                        // lower-casing it, so "API" stays "API".
                        .append(words[i].substring(1));
            }
        }
        return sb.toString();
    }

    private static String stripLeadingSlash(String uri) {
        String value = uri == null ? "" : uri;
        return value.startsWith("/") ? value.substring(1) : value;
    }
}
