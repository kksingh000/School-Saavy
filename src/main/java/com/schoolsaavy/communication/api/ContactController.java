package com.schoolsaavy.communication.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import com.schoolsaavy.common.web.RequestPagination;
import com.schoolsaavy.communication.service.ContactService;
import com.schoolsaavy.communication.service.ContactService.SubmitInput;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The public contact form, and the admin queue behind it.
 *
 * <p>{@code /api/contact/*} is <b>unauthenticated</b> — it is the marketing site's
 * enquiry form. {@code /api/admin/contact-submissions/*} is admin-only.
 *
 * <h2>Response envelopes</h2>
 * These endpoints do not all use the standard {@code {status, message, data}}
 * envelope, and the differences are preserved because the marketing site parses
 * them as they are:
 * <ul>
 *   <li>{@code form-token} returns a bare object: {@code {token, timestamp, expires_at}}.</li>
 *   <li>{@code submit} returns {@code {message, submission_id, status}} with 201,
 *       where {@code status} is the string {@code "success"} — not the envelope's
 *       status field, despite looking like it.</li>
 *   <li>{@code updateStatus} returns {@code {message, submission}}.</li>
 *   <li>The admin list returns the <b>raw paginator</b>, with no wrapper at all.</li>
 * </ul>
 * Four shapes across five endpoints. Normalising them would be tidier and would
 * break every existing caller.
 */
@RestController
@Tag(name = "Contact")
public class ContactController {

    private final ContactService service;

    public ContactController(ContactService service) {
        this.service = service;
    }

    /** {@code ContactFormRequest}, plus the two honeypot fields. */
    public record SubmitBody(
            @NotBlank(message = "The full name field is required.")
            @Size(max = 255, message = "The full name field must not be greater than 255 characters.")
            String full_name,

            @NotBlank(message = "The email field is required.")
            @Email(message = "The email field must be a valid email address.")
            String email,

            @NotBlank(message = "The school name field is required.")
            @Size(max = 255, message = "The school name field must not be greater than 255 characters.")
            String school_name,

            @NotNull(message = "The user role field is required.")
            String user_role,

            String total_students,
            String message,

            @NotBlank(message = "The form token field is required.")
            String form_token,

            Long timestamp,

            /** Honeypots: real users never see these, so any value means a bot. */
            String website,
            String phone
    ) {}

    public record UpdateStatusBody(
            @NotNull(message = "The status field is required.") String status,
            @Size(max = 1000, message = "The notes field must not be greater than 1000 characters.")
            String notes
    ) {}

    @JsonPropertyOrder({"token", "timestamp", "expires_at"})
    public record TokenResponse(
            @JsonProperty("token") String token,
            @JsonProperty("timestamp") long timestamp,
            @JsonProperty("expires_at") Instant expiresAt
    ) {}

    // --- public --------------------------------------------------------------

    @GetMapping("/api/contact/form-token")
    @Operation(summary = "Issue a single-use token the contact form must echo back")
    public ResponseEntity<TokenResponse> formToken(HttpServletRequest request) {
        var token = service.issueToken(clientIp(request));

        // Bare object, no envelope — as the source returns it.
        return ResponseEntity.ok(new TokenResponse(
                token.token(), token.timestamp(), token.expiresAt()));
    }

    @PostMapping("/api/contact/submit")
    @Operation(summary = "Submit a sales enquiry")
    public ResponseEntity<Map<String, Object>> submit(@Valid @RequestBody SubmitBody body,
                                                      HttpServletRequest request) {
        var submission = service.submit(new SubmitInput(
                body.full_name(), body.email(), body.school_name(), body.user_role(),
                body.total_students(), body.message(),
                body.form_token(), body.timestamp(),
                body.website(), body.phone(),
                clientIp(request), request.getHeader("User-Agent"),
                request.getHeader("Accept") != null));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("message", "Thank you for your inquiry! We will contact you within 24 hours.");
        payload.put("submission_id", submission.id());
        payload.put("status", "success");

        return ResponseEntity.status(HttpStatus.CREATED).body(payload);
    }

    // --- admin ---------------------------------------------------------------

    /**
     * The enquiry queue.
     *
     * <p>Returns the raw paginator, matching {@code response()->json($submissions)}
     * — no {@code {status, message, data}} wrapper.
     */
    @GetMapping("/api/admin/contact-submissions")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "List contact submissions")
    public ResponseEntity<LaravelPage<ContactService.SubmissionResponse>> index(
            @RequestParam(required = false) String status,
            @RequestParam(name = "from_date", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant fromDate,
            @RequestParam(name = "to_date", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant toDate,
            @RequestParam(required = false) String search,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "per_page", defaultValue = "15") int perPage,
            HttpServletRequest request) {

        var result = service.list(status, fromDate, toDate, search, page - 1, perPage);

        return ResponseEntity.ok(LaravelPage.from(result,
                RequestPagination.requestUrl(request), RequestPagination.queryParams(request)));
    }

    @PatchMapping("/api/admin/contact-submissions/{id}/status")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Move an enquiry along the sales pipeline")
    public ResponseEntity<Map<String, Object>> updateStatus(
            @PathVariable Long id, @Valid @RequestBody UpdateStatusBody body) {

        var submission = service.updateStatus(id, body.status(), body.notes());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("message", "Status updated successfully");
        payload.put("submission", submission);

        return ResponseEntity.ok(payload);
    }

    /**
     * Counts per pipeline status.
     *
     * <p>Not in the source's routes; the queue is otherwise only countable by
     * paging through it. Uses the standard envelope, being a new endpoint with no
     * existing callers to preserve.
     */
    @GetMapping("/api/admin/contact-submissions/statistics")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    @Operation(summary = "Contact submission counts by status")
    public ResponseEntity<ApiResponse<Map<String, Object>>> statistics() {
        return ResponseEntity.ok(ApiResponse.success(
                service.statistics(), "Contact statistics retrieved successfully"));
    }

    /**
     * The client's address.
     *
     * <p>Prefers {@code X-Forwarded-For}'s first entry, since the application runs
     * behind a proxy where {@code getRemoteAddr()} is the load balancer. The header
     * is client-controllable, so this value is only ever used for logging and the
     * advisory bot score — never for authorisation.
     */
    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
