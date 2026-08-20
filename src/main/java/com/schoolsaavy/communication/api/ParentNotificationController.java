package com.schoolsaavy.communication.api;

import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import com.schoolsaavy.common.web.RequestPagination;
import com.schoolsaavy.communication.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code /api/parent/notifications/*} — a parent's own notification inbox.
 *
 * <p>Every endpoint reads the recipient from the authenticated principal, never
 * from the path or body. That is what stops one parent reading another's inbox by
 * changing an id, and it is why {@code markAsRead} takes only a notification id:
 * the delivery row is located by {@code (notification, current user)}.
 *
 * <p>The source guards this group with {@code user.type:parent}. The same
 * restriction is expressed here with {@code @PreAuthorize}, so the endpoints are
 * unreachable by a teacher or admin token even though the underlying delivery
 * rows are not parent-specific.
 */
@RestController
@RequestMapping("/api/parent/notifications")
@PreAuthorize("hasRole('PARENT')")
@Tag(name = "Parent notifications")
public class ParentNotificationController {

    private final NotificationService service;

    public ParentNotificationController(NotificationService service) {
        this.service = service;
    }

    @GetMapping
    @Operation(summary = "The parent's notifications, newest first")
    public ResponseEntity<ApiResponse<LaravelPage<NotificationService.InboxResponse>>> index(
            @RequestParam(name = "unread_only", defaultValue = "false") boolean unreadOnly,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "per_page", defaultValue = "15") int perPage,
            @AuthenticationPrincipal AuthenticatedUser principal,
            HttpServletRequest request) {

        var result = service.inbox(principal.userId(), unreadOnly, page - 1, perPage);
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Notifications retrieved successfully"));
    }

    @GetMapping("/unread-count")
    @Operation(summary = "How many notifications the parent has not read")
    public ResponseEntity<ApiResponse<Map<String, Object>>> unreadCount(
            @AuthenticationPrincipal AuthenticatedUser principal) {

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("unread_count", service.unreadCount(principal.userId()));

        return ResponseEntity.ok(ApiResponse.success(
                payload, "Unread count retrieved successfully"));
    }

    @PatchMapping("/{notificationId}/read")
    @Operation(summary = "Mark one notification read")
    public ResponseEntity<ApiResponse<NotificationService.InboxResponse>> markRead(
            @PathVariable Long notificationId,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.ok(ApiResponse.success(
                service.markRead(principal.userId(), notificationId),
                "Notification marked as read"));
    }

    @PatchMapping("/{notificationId}/acknowledge")
    @Operation(summary = "Acknowledge a notification that requires it")
    public ResponseEntity<ApiResponse<NotificationService.InboxResponse>> markAcknowledged(
            @PathVariable Long notificationId,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.ok(ApiResponse.success(
                service.markAcknowledged(principal.userId(), notificationId),
                "Notification acknowledged"));
    }

    @PatchMapping("/mark-all-read")
    @Operation(summary = "Mark every unread notification read")
    public ResponseEntity<ApiResponse<Map<String, Object>>> markAllRead(
            @AuthenticationPrincipal AuthenticatedUser principal) {

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("marked_count", service.markAllRead(principal.userId()));

        return ResponseEntity.ok(ApiResponse.success(
                payload, "All notifications marked as read"));
    }
}
