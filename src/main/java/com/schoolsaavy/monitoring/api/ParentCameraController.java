package com.schoolsaavy.monitoring.api;

import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.monitoring.service.CameraAccessRules.Outcome;
import com.schoolsaavy.monitoring.service.CameraService;
import com.schoolsaavy.platform.access.RequireModule;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code /api/parent/cameras/*} — a parent watching their child's classroom.
 *
 * <p>The most privacy-sensitive surface in the application. Three things hold on
 * every request here:
 * <ol>
 *   <li>the parent is identified from the security principal, never from a
 *       parameter;</li>
 *   <li>a named {@code student_id} is verified to be that parent's child before it
 *       confers any access;</li>
 *   <li>every attempt — allowed or refused — is written to
 *       {@code camera_access_logs}.</li>
 * </ol>
 */
@RestController
@RequestMapping("/api/parent/cameras")
@PreAuthorize("hasRole('PARENT')")
@RequireModule("camera-monitoring")
@Tag(name = "Parent cameras")
public class ParentCameraController {

    private static final Logger log = LoggerFactory.getLogger(ParentCameraController.class);

    private final CameraService cameras;

    public ParentCameraController(CameraService cameras) {
        this.cameras = cameras;
    }

    public record StreamTokenBody(Long student_id) {}

    public record EndSessionBody(
            @NotNull(message = "The access log id field is required.") Long access_log_id
    ) {}

    @GetMapping("/accessible")
    @Operation(summary = "Cameras in the classes this parent's children attend")
    public ResponseEntity<ApiResponse<List<CameraService.ParentCameraResponse>>> accessible(
            @RequestParam(name = "student_id", required = false) Long studentId,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.ok(ApiResponse.success(
                cameras.accessibleTo(principal.userId(), studentId),
                "Class cameras retrieved successfully"));
    }

    /**
     * Requests credentials to watch a camera.
     *
     * <p>Decides first, then issues — the two are sequenced here rather than
     * inside the service so there is exactly one place where a denial can fail to
     * stop an issue.
     *
     * <p>A refusal returns <b>403 with the reason</b>. That is more than the source
     * says, and deliberately so: a parent told only "failed" has no way to know
     * whether to ask the school for permission or report a broken camera. The
     * reasons name states of the system, not facts about other people.
     */
    @PostMapping("/{cameraId}/stream-token")
    @Operation(summary = "Get a short-lived signed URL to watch a camera")
    public ResponseEntity<ApiResponse<?>> streamToken(
            @PathVariable Long cameraId,
            @RequestBody(required = false) StreamTokenBody body,
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest request) {

        Long studentId = body == null ? null : body.student_id();
        String ip = clientIp(request);
        String userAgent = request.getHeader("User-Agent");

        Outcome outcome = cameras.decideAccess(
                principal.userId(), cameraId, studentId, ip, userAgent);

        if (!outcome.isAllowed()) {
            log.info("Camera {} access denied for parent {}: {}",
                    cameraId, principal.userId(), outcome);

            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(
                    ApiResponse.success(reasonFor(outcome), "Camera access denied"));
        }

        return ResponseEntity.ok(ApiResponse.success(
                cameras.issueCredentials(principal.userId(), cameraId, studentId, ip, userAgent),
                "Streaming credentials generated successfully"));
    }

    @PostMapping("/end-session")
    @Operation(summary = "Close a viewing session")
    public ResponseEntity<ApiResponse<Map<String, Object>>> endSession(
            @Valid @RequestBody EndSessionBody body,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        boolean closed = cameras.endSession(principal.userId(), body.access_log_id());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("closed", closed);

        return closed
                ? ResponseEntity.ok(ApiResponse.success(payload, "Session ended successfully"))
                : ResponseEntity.status(HttpStatus.NOT_FOUND).body(
                        ApiResponse.success(payload, "Active session not found"));
    }

    /**
     * A denial reason a parent can act on.
     *
     * <p>Deliberately coarse. It says what is true of the camera or their own
     * enrolment, never anything about other people's permissions.
     */
    private static Map<String, Object> reasonFor(Outcome outcome) {
        String message = switch (outcome) {
            case DENIED_CAMERA_UNAVAILABLE -> "This camera is currently offline.";
            case DENIED_PRIVACY_LEVEL, DENIED_UNASSIGNED_CAMERA ->
                    "This camera is not available for parent viewing.";
            case DENIED_NO_PERMISSION ->
                    "Access to this camera requires approval from the school.";
            case DENIED_NO_ENROLLED_CHILD ->
                    "You do not have a child enrolled in this camera's classroom.";
            default -> "You do not have access to this camera.";
        };

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("reason", message);
        payload.put("code", outcome.name());
        return payload;
    }

    /** Behind a proxy the remote address is the load balancer. Logging only. */
    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
