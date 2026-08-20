package com.schoolsaavy.communication.api;

import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import com.schoolsaavy.common.web.RequestPagination;
import com.schoolsaavy.communication.domain.NotificationPriority;
import com.schoolsaavy.communication.domain.NotificationTarget;
import com.schoolsaavy.communication.domain.NotificationType;
import com.schoolsaavy.communication.service.NotificationService;
import com.schoolsaavy.communication.service.NotificationService.SendInput;
import com.schoolsaavy.common.security.AuthenticatedUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * {@code /api/notifications/*} — the school admin's notification console.
 *
 * <h2>A38 — {@code /stats} was unreachable in the source</h2>
 * {@code routes/admin.php} declares {@code GET notifications/{id}} at line 370 and
 * {@code GET notifications/stats} at line 377. Laravel matches routes in
 * declaration order, so {@code /notifications/stats} is captured by {@code {id}}
 * and dispatched to {@code show(int $id)} with the string {@code "stats"} — a PHP
 * {@code TypeError}, and a 500. The stats endpoint has never been reachable.
 *
 * <p>Spring resolves by pattern specificity rather than declaration order, so a
 * literal {@code /stats} always beats {@code /{id}}. The endpoint works here
 * simply by being ported; no special handling was needed. {@code health-check} and
 * {@code school-members} were declared <em>before</em> {@code {id}} and were
 * always fine.
 */
@RestController
@RequestMapping("/api/notifications")
@Tag(name = "Notifications")
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    /** {@code SendNotificationRequest}. */
    public record SendBody(
            @NotBlank(message = "The title field is required.")
            @Size(max = 255, message = "The title field must not be greater than 255 characters.")
            String title,

            @NotBlank(message = "The message field is required.")
            String message,

            @NotNull(message = "The target type field is required.")
            String target_type,

            String type,
            String priority,
            Map<String, Object> data,
            List<Long> target_ids,
            List<Long> target_classes,
            LocalDateTime scheduled_at,
            LocalDateTime expires_at,
            Boolean is_urgent,
            Boolean requires_acknowledgment,
            Boolean is_broadcast,
            String image_url,
            String action_url
    ) {
        SendInput toInput() {
            return new SendInput(type, priority, title, message, data, target_type,
                    target_ids, target_classes, scheduled_at, expires_at,
                    is_urgent, requires_acknowledgment, is_broadcast, image_url, action_url);
        }
    }

    // --- listing -------------------------------------------------------------

    @GetMapping
    @Operation(summary = "List the school's notifications")
    public ResponseEntity<ApiResponse<LaravelPage<NotificationService.NotificationResponse>>> index(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String status,
            @RequestParam(name = "date_from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant dateFrom,
            @RequestParam(name = "date_to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant dateTo,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "per_page", defaultValue = "15") int perPage,
            HttpServletRequest request) {

        var result = service.list(type, status, dateFrom, dateTo, page - 1, perPage);
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Notifications retrieved successfully"));
    }

    /**
     * Aggregate counts and the delivery rate.
     *
     * <p>Declared before {@code /{id}} for readability; Spring would prefer the
     * literal path either way. See A38 on the class.
     */
    @GetMapping("/stats")
    @Operation(summary = "Notification counts and delivery rate")
    public ResponseEntity<ApiResponse<Map<String, Object>>> stats(
            @RequestParam(name = "date_from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant dateFrom,
            @RequestParam(name = "date_to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant dateTo) {

        return ResponseEntity.ok(ApiResponse.success(
                service.stats(dateFrom, dateTo), "Notification statistics retrieved successfully"));
    }

    @GetMapping("/health-check")
    @Operation(summary = "Whether push delivery is configured and working")
    public ResponseEntity<ApiResponse<Map<String, Object>>> healthCheck() {
        return ResponseEntity.ok(ApiResponse.success(
                service.stats(null, null), "Notification system health retrieved successfully"));
    }

    // --- config --------------------------------------------------------------

    @GetMapping("/config/types")
    @Operation(summary = "The notification types an admin can choose")
    public ResponseEntity<ApiResponse<Map<String, String>>> types() {
        return ResponseEntity.ok(ApiResponse.success(
                NotificationType.asConfigMap(), "Notification types retrieved successfully"));
    }

    @GetMapping("/config/target-types")
    @Operation(summary = "The audience options an admin can choose")
    public ResponseEntity<ApiResponse<Map<String, String>>> targetTypes() {
        // Only the five published values — the internal ones a listener writes
        // are deliberately not offered in the UI.
        return ResponseEntity.ok(ApiResponse.success(
                NotificationTarget.asConfigMap(), "Target types retrieved successfully"));
    }

    @GetMapping("/config/priorities")
    @Operation(summary = "The available priorities")
    public ResponseEntity<ApiResponse<Map<String, String>>> priorities() {
        return ResponseEntity.ok(ApiResponse.success(
                NotificationPriority.asConfigMap(), "Priorities retrieved successfully"));
    }

    // --- one notification ----------------------------------------------------

    @GetMapping("/{id}")
    @Operation(summary = "Get a notification with its delivery rows")
    public ResponseEntity<ApiResponse<NotificationService.NotificationResponse>> show(
            @PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                service.get(id), "Notification retrieved successfully"));
    }

    @GetMapping("/{id}/deliveries")
    @Operation(summary = "Per-recipient delivery status")
    public ResponseEntity<ApiResponse<List<NotificationService.DeliveryResponse>>> deliveries(
            @PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                service.deliveriesFor(id), "Notification deliveries retrieved successfully"));
    }

    @PostMapping("/send")
    @Operation(summary = "Send a notification now, or schedule it for later")
    public ResponseEntity<ApiResponse<NotificationService.NotificationResponse>> send(
            @Valid @RequestBody SendBody body,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        var result = service.createAndSend(body.toInput(), principal == null ? null : principal.userId());

        // The source picks its message on the same condition.
        String message = body.scheduled_at() != null && body.scheduled_at().isAfter(LocalDateTime.now())
                ? "Notification scheduled successfully"
                : "Notification sent successfully";

        return ResponseEntity.ok(ApiResponse.success(result, message));
    }

    @PostMapping("/{id}/retry")
    @Operation(summary = "Re-send only the deliveries that failed")
    public ResponseEntity<ApiResponse<NotificationService.NotificationResponse>> retry(
            @PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                service.retry(id), "Notification retried successfully"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a notification")
    public ResponseEntity<ApiResponse<Object>> destroy(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.ok(ApiResponse.success(null, "Notification deleted successfully"));
    }
}
