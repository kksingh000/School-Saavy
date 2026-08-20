package com.schoolsaavy.platform.api;

import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import com.schoolsaavy.platform.service.ActivityLogQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code /api/activity-logs/*} — read access to the audit trail.
 *
 * <p>Note the source passes the paginator <em>straight</em> into
 * {@code successResponse()}, so the Laravel pagination object appears nested under
 * {@code data} rather than the collection alone. {@link LaravelPage} reproduces
 * that inner shape exactly.
 *
 * <p>This route group is excluded from {@code track.activity} — otherwise reading
 * the audit log would itself generate audit entries.
 */
@RestController
@RequestMapping("/api/activity-logs")
@Tag(name = "Activity logs")
public class ActivityLogController {

    private final ActivityLogQueryService queryService;

    public ActivityLogController(ActivityLogQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping
    @Operation(summary = "Filtered, paginated audit entries for the caller's school")
    public ResponseEntity<?> index(
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "per_page",
                    defaultValue = "" + ActivityLogQueryService.DEFAULT_PER_PAGE) int perPage,
            @RequestParam(value = "module", required = false) String module,
            @RequestParam(value = "action", required = false) String action,
            @RequestParam(value = "severity", required = false) String severity,
            @RequestParam(value = "user_id", required = false) Long userId,
            @RequestParam(value = "date_from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(value = "date_to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(value = "search", required = false) String search,
            HttpServletRequest request) {

        var filters = new ActivityLogQueryService.LogFilters(
                module, action, severity, userId, dateFrom, dateTo, search);

        // Laravel pages are 1-indexed; Spring's are 0-indexed.
        var results = queryService.search(filters, Math.max(page - 1, 0), perPage);

        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(results, requestUrl(request), queryParams(request)),
                "Activity logs retrieved successfully"));
    }

    @GetMapping("/statistics")
    @Operation(summary = "Entry counts grouped by action over a trailing window")
    public ResponseEntity<?> statistics(@RequestParam(value = "days", defaultValue = "30") int days) {
        return ResponseEntity.ok(ApiResponse.success(
                queryService.statistics(days), "Statistics retrieved successfully"));
    }

    @GetMapping("/my-activity")
    @Operation(summary = "The calling user's own audit entries")
    public ResponseEntity<?> myActivity(
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "per_page",
                    defaultValue = "" + ActivityLogQueryService.DEFAULT_PER_PAGE) int perPage,
            HttpServletRequest request) {

        var results = queryService.myActivity(Math.max(page - 1, 0), perPage);

        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(results, requestUrl(request), queryParams(request)),
                "Your activity retrieved successfully"));
    }

    @GetMapping("/entity")
    @Operation(summary = "Every audit entry touching one record")
    public ResponseEntity<?> entityActivity(
            @RequestParam("subject_type") String subjectType,
            @RequestParam("subject_id") Long subjectId) {

        return ResponseEntity.ok(ApiResponse.success(
                queryService.entityActivity(subjectType, subjectId),
                "Entity activity retrieved successfully"));
    }

    /**
     * {@code GET /api/activity-logs/export}.
     *
     * <p>Returns the filtered rows as JSON rather than a file download; the source
     * does the same, leaving CSV generation to the client.
     */
    @GetMapping("/export")
    @Operation(summary = "Filtered audit entries for export")
    public ResponseEntity<?> export(
            @RequestParam(value = "module", required = false) String module,
            @RequestParam(value = "action", required = false) String action,
            @RequestParam(value = "severity", required = false) String severity,
            @RequestParam(value = "user_id", required = false) Long userId,
            @RequestParam(value = "date_from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(value = "date_to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(value = "search", required = false) String search,
            @RequestParam(value = "limit", defaultValue = "500") int limit) {

        var filters = new ActivityLogQueryService.LogFilters(
                module, action, severity, userId, dateFrom, dateTo, search);

        var results = queryService.search(filters, 0, limit);

        return ResponseEntity.ok(ApiResponse.success(
                results.getContent(), "Activity logs exported successfully"));
    }

    /** Request URL without its query string, for building pagination links. */
    private static String requestUrl(HttpServletRequest request) {
        StringBuffer url = request.getRequestURL();
        return url == null ? request.getRequestURI() : url.toString();
    }

    /** Query parameters to preserve in pagination links, minus `page`. */
    private static Map<String, String> queryParams(HttpServletRequest request) {
        Map<String, String> params = new LinkedHashMap<>();
        request.getParameterMap().forEach((key, values) -> {
            if (!"page".equals(key) && values != null && values.length > 0) {
                params.put(key, values[0]);
            }
        });
        return params;
    }
}
