package com.schoolsaavy.communication.api;

import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import com.schoolsaavy.common.web.RequestPagination;
import com.schoolsaavy.communication.service.EventService;
import com.schoolsaavy.communication.service.EventService.EventInput;
import com.schoolsaavy.platform.access.RequireModule;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

/**
 * {@code /api/events/*} — the school calendar.
 *
 * <p>Gated on the {@code communication} module, which the source checks at the top
 * of all fourteen handlers.
 *
 * <p>Route ordering is worth noting: the source declares {@code GET events/{id}}
 * <em>after</em> its literal paths ({@code todays}, {@code upcoming},
 * {@code calendar}, {@code unacknowledged}, {@code statistics}, {@code type/{type}}),
 * so unlike the notifications routes it has no shadowing bug. Spring would prefer
 * the literals regardless.
 */
@RestController
@RequestMapping("/api/events")
@RequireModule("communication")
@Tag(name = "Events")
public class EventController {

    private final EventService service;

    public EventController(EventService service) {
        this.service = service;
    }

    public record EventBody(
            @NotBlank(message = "The title field is required.")
            @Size(max = 255, message = "The title field must not be greater than 255 characters.")
            String title,

            @NotNull(message = "The type field is required.") String type,

            @NotNull(message = "The event date field is required.") LocalDate event_date,

            String description,
            String priority,
            LocalTime start_time,
            LocalTime end_time,
            String location,
            List<String> target_audience,
            List<Long> affected_classes,
            Boolean is_recurring,
            String recurrence_type,
            LocalDate recurrence_end_date,
            Boolean requires_acknowledgment,
            Boolean is_published,
            List<String> attachments
    ) {
        EventInput toInput() {
            return new EventInput(title, description, type, priority, event_date,
                    start_time, end_time, location, target_audience, affected_classes,
                    is_recurring, recurrence_type, recurrence_end_date,
                    requires_acknowledgment, is_published, attachments);
        }
    }

    public record AcknowledgeBody(String comments) {}

    public record DuplicateBody(
            @NotNull(message = "The event date field is required.") LocalDate event_date
    ) {}

    // --- listing -------------------------------------------------------------

    @GetMapping
    @Operation(summary = "List events")
    public ResponseEntity<ApiResponse<LaravelPage<EventService.EventResponse>>> index(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String priority,
            @RequestParam(required = false) String audience,
            @RequestParam(name = "date_from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(name = "date_to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(name = "include_unpublished", defaultValue = "false") boolean includeUnpublished,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "per_page", defaultValue = "15") int perPage,
            HttpServletRequest request) {

        var result = service.list(type, priority, audience, dateFrom, dateTo,
                includeUnpublished, page - 1, perPage);

        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Events retrieved successfully"));
    }

    @GetMapping("/todays")
    @Operation(summary = "Events happening today")
    public ResponseEntity<ApiResponse<List<EventService.EventResponse>>> todaysEvents() {
        return ResponseEntity.ok(ApiResponse.success(
                service.today(), "Today's events retrieved successfully"));
    }

    @GetMapping("/upcoming")
    @Operation(summary = "Events from today onwards")
    public ResponseEntity<ApiResponse<List<EventService.EventResponse>>> upcomingEvents(
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String priority) {

        return ResponseEntity.ok(ApiResponse.success(
                service.upcoming(type, priority), "Upcoming events retrieved successfully"));
    }

    @GetMapping("/calendar")
    @Operation(summary = "Events in a date range, defaulting to the current month")
    public ResponseEntity<ApiResponse<List<EventService.EventResponse>>> calendar(
            @RequestParam(name = "date_from", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(name = "date_to", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo) {

        return ResponseEntity.ok(ApiResponse.success(
                service.calendar(dateFrom, dateTo), "Calendar events retrieved successfully"));
    }

    @GetMapping("/unacknowledged")
    @Operation(summary = "Events awaiting the caller's acknowledgment")
    public ResponseEntity<ApiResponse<List<EventService.EventResponse>>> unacknowledged(
            @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.ok(ApiResponse.success(
                service.unacknowledged(principal.userId()),
                "Unacknowledged events retrieved successfully"));
    }

    @GetMapping("/statistics")
    @Operation(summary = "Event counts by type and priority")
    public ResponseEntity<ApiResponse<Map<String, Object>>> statistics(
            @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.ok(ApiResponse.success(
                service.statistics(principal.userId()), "Event statistics retrieved successfully"));
    }

    @GetMapping("/type/{type}")
    @Operation(summary = "Upcoming events of one type")
    public ResponseEntity<ApiResponse<List<EventService.EventResponse>>> byType(
            @PathVariable String type) {

        return ResponseEntity.ok(ApiResponse.success(
                service.byType(type), "Events retrieved successfully"));
    }

    // --- one event -----------------------------------------------------------

    @GetMapping("/{id}")
    @Operation(summary = "Get an event")
    public ResponseEntity<ApiResponse<EventService.EventResponse>> show(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                service.get(id), "Event retrieved successfully"));
    }

    @PostMapping
    @Operation(summary = "Create an event, expanding any recurrence")
    public ResponseEntity<ApiResponse<EventService.EventResponse>> store(
            @Valid @RequestBody EventBody body,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                service.create(body.toInput(), principal.userId()), "Event created successfully"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an event")
    public ResponseEntity<ApiResponse<EventService.EventResponse>> update(
            @PathVariable Long id, @Valid @RequestBody EventBody body) {

        return ResponseEntity.ok(ApiResponse.success(
                service.update(id, body.toInput()), "Event updated successfully"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete an event")
    public ResponseEntity<ApiResponse<Object>> destroy(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.ok(ApiResponse.success(null, "Event deleted successfully"));
    }

    @PostMapping("/{id}/duplicate")
    @Operation(summary = "Copy an event onto another date")
    public ResponseEntity<ApiResponse<EventService.EventResponse>> duplicate(
            @PathVariable Long id,
            @Valid @RequestBody DuplicateBody body,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                service.duplicate(id, body.event_date(), principal.userId()),
                "Event duplicated successfully"));
    }

    // --- acknowledgments -----------------------------------------------------

    @PostMapping("/{id}/acknowledge")
    @Operation(summary = "Acknowledge an event")
    public ResponseEntity<ApiResponse<EventService.AcknowledgmentResponse>> acknowledge(
            @PathVariable Long id,
            @RequestBody(required = false) AcknowledgeBody body,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        String comments = body == null ? null : body.comments();
        return ResponseEntity.ok(ApiResponse.success(
                service.acknowledge(id, principal.userId(), comments),
                "Event acknowledged successfully"));
    }

    @GetMapping("/{id}/acknowledgments")
    @Operation(summary = "Who has acknowledged an event")
    public ResponseEntity<ApiResponse<List<EventService.AcknowledgmentResponse>>> acknowledgments(
            @PathVariable Long id) {

        return ResponseEntity.ok(ApiResponse.success(
                service.acknowledgmentsFor(id), "Event acknowledgments retrieved successfully"));
    }
}
