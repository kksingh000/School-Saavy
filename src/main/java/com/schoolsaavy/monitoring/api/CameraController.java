package com.schoolsaavy.monitoring.api;

import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import com.schoolsaavy.common.web.RequestPagination;
import com.schoolsaavy.common.web.cache.ApiCache;
import com.schoolsaavy.monitoring.service.CameraPermissionService;
import com.schoolsaavy.monitoring.service.CameraPermissionService.CreateInput;
import com.schoolsaavy.monitoring.service.CameraService;
import com.schoolsaavy.platform.access.RequireModule;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;

/**
 * {@code /api/cameras/*} — camera administration.
 *
 * <p>Admin-facing, so responses include {@code stream_url} and {@code rtmp_url};
 * the parent-facing controller deliberately omits them.
 *
 * <p>Route ordering note: the source puts {@code system/analytics} before
 * {@code {id}} with the comment "must be before {id} routes", having evidently been
 * bitten by the shadowing that still breaks {@code notifications/stats} (A38).
 * Spring prefers literal segments regardless of declaration order.
 */
@RestController
@RequestMapping("/api/cameras")
@RequireModule("camera-monitoring")
@Tag(name = "Cameras")
public class CameraController {

    private final CameraService cameras;
    private final CameraPermissionService permissions;

    public CameraController(CameraService cameras, CameraPermissionService permissions) {
        this.cameras = cameras;
        this.permissions = permissions;
    }

    public record PermissionBody(
            @NotNull(message = "The camera id field is required.") Long camera_id,
            @NotNull(message = "The parent id field is required.") Long parent_id,
            @NotNull(message = "The student id field is required.") Long student_id,
            String permission_type,
            LocalDateTime access_start_time,
            LocalDateTime access_end_time,
            @Size(max = 1000, message = "The justification field must not be greater than 1000 characters.")
            String justification
    ) {
        CreateInput toInput() {
            return new CreateInput(camera_id, parent_id, student_id, permission_type,
                    access_start_time, access_end_time, justification);
        }
    }

    public record ApproveBody(LocalDateTime access_start_time, LocalDateTime access_end_time) {}

    public record RejectBody(
            @Size(max = 1000, message = "The reason field must not be greater than 1000 characters.")
            String reason
    ) {}

    // --- cameras -------------------------------------------------------------

    @GetMapping
    @Operation(summary = "List the school's cameras")
    public ResponseEntity<ApiResponse<LaravelPage<CameraService.AdminCameraResponse>>> index(
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type,
            @RequestParam(name = "room_id", required = false) Long roomId,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "per_page", defaultValue = "15") int perPage,
            HttpServletRequest request) {

        var result = cameras.list(status, type, roomId, page - 1, perPage);
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Cameras retrieved successfully"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a camera")
    public ResponseEntity<ApiResponse<CameraService.AdminCameraResponse>> show(
            @PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                cameras.get(id), "Camera retrieved successfully"));
    }

    /**
     * Whether permission enforcement can safely be switched on for this school.
     *
     * <p>Not in the source, which has no enforcement to switch. See D-066.
     */
    @GetMapping("/access-enforcement-readiness")
    @Operation(summary = "Whether camera permission enforcement can safely be enabled")
    public ResponseEntity<ApiResponse<java.util.Map<String, Object>>> enforcementReadiness() {
        return ResponseEntity.ok(ApiResponse.success(
                cameras.enforcementReadiness(),
                "Camera access enforcement readiness retrieved successfully"));
    }

    @GetMapping("/system/analytics")
    @ApiCache(ttlSeconds = 180, varyBySchool = true, tags = {"cameras"})
    @Operation(summary = "Camera counts and viewing statistics across the school")
    public ResponseEntity<ApiResponse<java.util.Map<String, Object>>> systemAnalytics(
            @RequestParam(name = "from", required = false)
            @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime from,
            @RequestParam(name = "to", required = false)
            @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime to) {

        return ResponseEntity.ok(ApiResponse.success(
                cameras.systemAnalytics(from, to), "System analytics retrieved successfully"));
    }

    /**
     * Viewing statistics for one camera.
     *
     * <p>The denial count is the number worth watching: a camera accumulating
     * refusals is either misconfigured or being probed.
     */
    @GetMapping("/{id}/analytics")
    @ApiCache(ttlSeconds = 180, varyBySchool = true, tags = {"cameras"})
    @Operation(summary = "Viewing statistics for one camera")
    public ResponseEntity<ApiResponse<java.util.Map<String, Object>>> cameraAnalytics(
            @PathVariable Long id,
            @RequestParam(name = "from", required = false)
            @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime from,
            @RequestParam(name = "to", required = false)
            @org.springframework.format.annotation.DateTimeFormat(
                    iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME)
            LocalDateTime to) {

        return ResponseEntity.ok(ApiResponse.success(
                cameras.cameraAnalytics(id, from, to), "Camera analytics retrieved successfully"));
    }

    // --- permissions ---------------------------------------------------------

    @GetMapping("/permissions/list")
    @Operation(summary = "List camera access requests and grants")
    public ResponseEntity<ApiResponse<LaravelPage<CameraPermissionService.PermissionResponse>>>
    listPermissions(@RequestParam(required = false) String status,
                    @RequestParam(name = "camera_id", required = false) Long cameraId,
                    @RequestParam(name = "parent_id", required = false) Long parentId,
                    @RequestParam(name = "page", defaultValue = "1") int page,
                    @RequestParam(name = "per_page", defaultValue = "15") int perPage,
                    HttpServletRequest request) {

        var result = permissions.list(status, cameraId, parentId, page - 1, perPage);
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Camera permissions retrieved successfully"));
    }

    @PostMapping("/permissions/create")
    @Operation(summary = "Create or reset a camera access request")
    public ResponseEntity<ApiResponse<CameraPermissionService.PermissionResponse>> createPermission(
            @Valid @RequestBody PermissionBody body) {

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                permissions.request(body.toInput()), "Camera permission created successfully"));
    }

    @PatchMapping("/permissions/{permissionId}/approve")
    @Operation(summary = "Approve a camera access request")
    public ResponseEntity<ApiResponse<CameraPermissionService.PermissionResponse>> approve(
            @PathVariable Long permissionId,
            @RequestBody(required = false) ApproveBody body,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        LocalDateTime start = body == null ? null : body.access_start_time();
        LocalDateTime end = body == null ? null : body.access_end_time();

        return ResponseEntity.ok(ApiResponse.success(
                permissions.approve(permissionId, principal.userId(), start, end),
                "Camera access approved successfully"));
    }

    @PatchMapping("/permissions/{permissionId}/reject")
    @Operation(summary = "Reject a camera access request")
    public ResponseEntity<ApiResponse<CameraPermissionService.PermissionResponse>> reject(
            @PathVariable Long permissionId,
            @RequestBody(required = false) RejectBody body,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.ok(ApiResponse.success(
                permissions.reject(permissionId, principal.userId(),
                        body == null ? null : body.reason()),
                "Camera access rejected successfully"));
    }

    /**
     * Switches an approved grant off without rejecting it.
     *
     * <p>Not in the source's routes: it can approve and reject, but has no way to
     * suspend a grant it already approved short of a database edit.
     */
    @PatchMapping("/permissions/{permissionId}/revoke")
    @Operation(summary = "Suspend an approved grant without rejecting it")
    public ResponseEntity<ApiResponse<CameraPermissionService.PermissionResponse>> revoke(
            @PathVariable Long permissionId) {

        return ResponseEntity.ok(ApiResponse.success(
                permissions.revoke(permissionId), "Camera access revoked successfully"));
    }
}
