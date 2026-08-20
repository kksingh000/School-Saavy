package com.schoolsaavy.communication.api;

import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.communication.service.DeviceTokenService;
import com.schoolsaavy.communication.service.DeviceTokenService.RegisterInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code /api/device/*} — push-notification device registration.
 *
 * <p>Authenticated but <b>not</b> school-scoped: the source mounts these under
 * {@code auth:sanctum} alone, without {@code school.status} or
 * {@code inject.school}. A device belongs to a user account, not to a tenant —
 * which matters for a parent with children at two schools, whose single handset
 * must receive from both.
 *
 * <p>The same two endpoints are declared twice in the source: once at
 * {@code /api/device/*} in {@code api.php} and again inside the parent group at
 * {@code /api/parent/device/*}. Both reach the same controller methods. Both paths
 * are served here so existing clients on either keep working.
 */
@RestController
@Tag(name = "Device tokens")
public class DeviceTokenController {

    private final DeviceTokenService service;

    public DeviceTokenController(DeviceTokenService service) {
        this.service = service;
    }

    /** {@code RegisterDeviceTokenRequest}. */
    public record RegisterBody(
            @NotBlank(message = "The device id field is required.")
            @Size(max = 255, message = "The device id field must not be greater than 255 characters.")
            String device_id,

            @NotBlank(message = "The firebase token field is required.")
            @Size(max = 255, message = "The firebase token field must not be greater than 255 characters.")
            String firebase_token,

            String device_type,
            String app_version,
            String device_name
    ) {
        RegisterInput toInput() {
            return new RegisterInput(device_id, firebase_token, device_type, app_version, device_name);
        }
    }

    public record DeactivateBody(
            @NotBlank(message = "The device id field is required.") String device_id
    ) {}

    @PostMapping({"/api/device/register-token", "/api/parent/device/register-token"})
    @Operation(summary = "Register or refresh this device's push token")
    public ResponseEntity<ApiResponse<DeviceTokenService.DeviceResponse>> register(
            @Valid @RequestBody RegisterBody body,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.ok(ApiResponse.success(
                service.register(principal.userId(), body.toInput()),
                "Device token registered successfully"));
    }

    @PostMapping({"/api/device/deactivate-token", "/api/parent/device/deactivate-token"})
    @Operation(summary = "Stop sending push notifications to this device")
    public ResponseEntity<ApiResponse<Map<String, Object>>> deactivate(
            @Valid @RequestBody DeactivateBody body,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        boolean deactivated = service.deactivate(principal.userId(), body.device_id());

        Map<String, Object> payload = new LinkedHashMap<>();
        // Reported rather than raised as an error: deactivating an already-inactive
        // device is not a failure, and the client has nothing useful to do with a
        // 404 here.
        payload.put("deactivated", deactivated);

        return ResponseEntity.ok(ApiResponse.success(
                payload, "Device token deactivated successfully"));
    }

    /**
     * The caller's registered devices.
     *
     * <p>Not in the source's routes, but a user cannot otherwise discover which
     * devices are registered against their account — needed to deactivate one they
     * no longer have.
     */
    @GetMapping("/api/device/tokens")
    @Operation(summary = "List this user's active devices")
    public ResponseEntity<ApiResponse<List<DeviceTokenService.DeviceResponse>>> list(
            @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.ok(ApiResponse.success(
                service.listActive(principal.userId()), "Device tokens retrieved successfully"));
    }
}
