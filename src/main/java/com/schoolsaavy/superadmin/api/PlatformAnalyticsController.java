package com.schoolsaavy.superadmin.api;

import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.cache.ApiCache;
import com.schoolsaavy.superadmin.service.PlatformAnalyticsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * {@code /api/super-admin/analytics/*} — platform-wide reporting.
 *
 * <p>Cross-tenant, guarded at the class level.
 *
 * <p>Cached with {@code varyBySchool = false}: a super-admin has no school, and
 * keying these entries by one would either miss on every request or — worse — key
 * platform-wide numbers under whichever school happened to be bound.
 */
@RestController
@RequestMapping("/api/super-admin/analytics")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@Tag(name = "Super admin — analytics")
public class PlatformAnalyticsController {

    private final PlatformAnalyticsService analytics;

    public PlatformAnalyticsController(PlatformAnalyticsService analytics) {
        this.analytics = analytics;
    }

    @GetMapping("/platform-overview")
    @ApiCache(ttlSeconds = 300, varyBySchool = false, varyByUser = false, tags = {"platform"})
    @Operation(summary = "Headline counts across every school")
    public ResponseEntity<ApiResponse<Map<String, Object>>> platformOverview() {
        return ResponseEntity.ok(ApiResponse.success(
                analytics.platformOverview(), "Platform overview retrieved successfully"));
    }

    @GetMapping("/schools")
    @ApiCache(ttlSeconds = 300, varyBySchool = false, varyByUser = false, tags = {"platform"})
    @Operation(summary = "Size and subscription counts per school")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> schoolAnalytics() {
        return ResponseEntity.ok(ApiResponse.success(
                analytics.schoolAnalytics(), "School analytics retrieved successfully"));
    }

    @GetMapping("/schools/top-performing")
    @ApiCache(ttlSeconds = 300, varyBySchool = false, varyByUser = false, tags = {"platform"})
    @Operation(summary = "Schools ranked by mean assessment percentage")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> topSchools() {
        return ResponseEntity.ok(ApiResponse.success(
                analytics.topSchools(), "Top performing schools retrieved successfully"));
    }

    @GetMapping("/schools/{id}/detailed")
    @ApiCache(ttlSeconds = 300, varyBySchool = false, varyByUser = false, tags = {"platform"})
    @Operation(summary = "One school's counts")
    public ResponseEntity<ApiResponse<Map<String, Object>>> schoolDetail(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                analytics.schoolDetail(id), "School analytics retrieved successfully"));
    }

    @GetMapping("/modules/usage")
    @ApiCache(ttlSeconds = 300, varyBySchool = false, varyByUser = false, tags = {"platform"})
    @Operation(summary = "How many schools hold each module")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> moduleUsage() {
        return ResponseEntity.ok(ApiResponse.success(
                analytics.moduleUsage(), "Module usage retrieved successfully"));
    }

    @GetMapping("/media/statistics")
    @ApiCache(ttlSeconds = 300, varyBySchool = false, varyByUser = false, tags = {"platform"})
    @Operation(summary = "Media counts and storage across the platform")
    public ResponseEntity<ApiResponse<Map<String, Object>>> mediaStatistics() {
        return ResponseEntity.ok(ApiResponse.success(
                analytics.mediaStatistics(), "Media statistics retrieved successfully"));
    }

    @GetMapping("/users/growth")
    @ApiCache(ttlSeconds = 300, varyBySchool = false, varyByUser = false, tags = {"platform"})
    @Operation(summary = "New user accounts per month over the last year")
    public ResponseEntity<ApiResponse<Map<String, Object>>> userGrowth() {
        return ResponseEntity.ok(ApiResponse.success(
                analytics.userGrowth(), "User growth retrieved successfully"));
    }
}
