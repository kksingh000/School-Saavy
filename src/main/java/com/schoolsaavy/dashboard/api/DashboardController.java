package com.schoolsaavy.dashboard.api;

import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.cache.ApiCache;
import com.schoolsaavy.dashboard.service.DashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * {@code /api/dashboard} and {@code /api/dashboard/*} — the admin landing screen.
 *
 * <p>The source caches the main dashboard for 180s varying by school <em>and</em>
 * user; the analytics blocks it leaves uncached despite the comment saying
 * otherwise ("longer cache for expensive queries" sits above a group with no cache
 * middleware). Each block is now a single aggregate, so they are cached at the same
 * 180s rather than left to run per request.
 *
 * <h2>Role scoping</h2>
 * The source branches on {@code user_type} inside one handler, returning an admin,
 * teacher or parent dashboard from the same route — and errors with
 * "Invalid user type" for anyone else. Only the school-admin variant is ported
 * here; the teacher and parent dashboards are separate endpoints elsewhere in the
 * API ({@code /api/teacher/dashboard-stats}, the parent statistics endpoints) and
 * duplicating them behind this route would create two sources of truth.
 * Recorded in the migration matrix.
 */
@RestController
@RequestMapping("/api/dashboard")
@Tag(name = "Dashboard")
public class DashboardController {

    private final DashboardService dashboard;

    public DashboardController(DashboardService dashboard) {
        this.dashboard = dashboard;
    }

    @GetMapping
    @ApiCache(ttlSeconds = 180, varyBySchool = true, varyByUser = true, tags = {"dashboard"})
    @Operation(summary = "The school administrator's dashboard")
    public ResponseEntity<ApiResponse<Map<String, Object>>> index() {
        return ResponseEntity.ok(ApiResponse.success(
                dashboard.schoolAdminDashboard(), "Dashboard data retrieved successfully"));
    }

    @GetMapping("/attendance-graph")
    @ApiCache(ttlSeconds = 180, varyBySchool = true, tags = {"dashboard"})
    @Operation(summary = "Daily attendance over the last 30 days")
    public ResponseEntity<ApiResponse<Map<String, Object>>> attendanceGraph() {
        return ResponseEntity.ok(ApiResponse.success(
                dashboard.attendanceGraph(), "Attendance graph data retrieved successfully"));
    }

    @GetMapping("/fee-analytics")
    @ApiCache(ttlSeconds = 180, varyBySchool = true, tags = {"dashboard"})
    @Operation(summary = "Fees collected against fees owed, by month")
    public ResponseEntity<ApiResponse<Map<String, Object>>> feeAnalytics() {
        return ResponseEntity.ok(ApiResponse.success(
                dashboard.feeCollection(), "Fee collection analytics retrieved successfully"));
    }

    @GetMapping("/performance-analytics")
    @ApiCache(ttlSeconds = 180, varyBySchool = true, tags = {"dashboard"})
    @Operation(summary = "Mean assessment percentage by class and subject")
    public ResponseEntity<ApiResponse<Map<String, Object>>> performanceAnalytics(
            @RequestParam(name = "academic_year_id", required = false) Long academicYearId) {

        return ResponseEntity.ok(ApiResponse.success(
                dashboard.performanceAnalytics(academicYearId),
                "Student performance analytics retrieved successfully"));
    }

    @GetMapping("/class-distribution")
    @ApiCache(ttlSeconds = 180, varyBySchool = true, tags = {"dashboard"})
    @Operation(summary = "Student headcount per class")
    public ResponseEntity<ApiResponse<Map<String, Object>>> classDistribution() {
        return ResponseEntity.ok(ApiResponse.success(
                dashboard.classDistribution(), "Class distribution retrieved successfully"));
    }

    @GetMapping("/assignment-statistics")
    @ApiCache(ttlSeconds = 180, varyBySchool = true, tags = {"dashboard"})
    @Operation(summary = "Assignment and submission counts by status")
    public ResponseEntity<ApiResponse<Map<String, Object>>> assignmentStatistics() {
        return ResponseEntity.ok(ApiResponse.success(
                dashboard.assignmentStatistics(), "Assignment statistics retrieved successfully"));
    }

    /**
     * The next few published events.
     *
     * <p>Not a separate route in the source — it is only embedded in the dashboard
     * payload. Exposed here so a client refreshing one panel need not re-fetch the
     * whole screen.
     */
    @GetMapping("/upcoming-events")
    @ApiCache(ttlSeconds = 180, varyBySchool = true, tags = {"dashboard", "events"})
    @Operation(summary = "The next few published events")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> upcomingEvents() {
        return ResponseEntity.ok(ApiResponse.success(
                dashboard.upcomingEvents(), "Upcoming events retrieved successfully"));
    }
}
