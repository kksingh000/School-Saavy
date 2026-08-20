package com.schoolsaavy.academics.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.academics.service.AcademicYearService;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code /api/academic-years/*} — the academic-year lifecycle.
 *
 * <p><b>Route-order note.</b> {@code get-current} is declared before the
 * {@code {id}} routes in the PHP file so it is not captured as an id. Spring
 * prefers the literal segment regardless.
 */
@RestController
@RequestMapping("/api/academic-years")
@Tag(name = "Academic years")
public class AcademicYearController {

    private final AcademicYearService service;

    public AcademicYearController(AcademicYearService service) {
        this.service = service;
    }

    @GetMapping("/get-current")
    @Operation(summary = "The school's current academic year, if one is set")
    public ResponseEntity<?> getCurrent() {
        return service.getCurrent()
                .map(year -> ResponseEntity.ok(
                        ApiResponse.success(year, "Current academic year retrieved successfully")))
                .orElseGet(() -> ResponseEntity.ok(
                        ApiResponse.success(null, "No current academic year set")));
    }

    @GetMapping
    @Operation(summary = "Academic years for the caller's school, newest first")
    public ResponseEntity<?> index(
            @RequestParam(value = "page", defaultValue = "1") int page,
            @RequestParam(value = "per_page", defaultValue = "10") int perPage,
            HttpServletRequest request) {

        // Laravel pages are 1-indexed; Spring's are 0-indexed.
        var results = service.list(Math.max(page - 1, 0), Math.max(perPage, 1));

        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(results, requestUrl(request), queryParams(request)),
                "Academic years retrieved successfully"));
    }

    @PostMapping
    @Operation(summary = "Create an academic year")
    public ResponseEntity<?> store(@Valid @RequestBody AcademicYearRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                service.create(request.toInput()), "Academic year created successfully"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "A single academic year")
    public ResponseEntity<?> show(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                service.get(id), "Academic year retrieved successfully"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an academic year")
    public ResponseEntity<?> update(@PathVariable Long id,
                                    @Valid @RequestBody AcademicYearRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                service.update(id, request.toInput()), "Academic year updated successfully"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Soft-delete an academic year")
    public ResponseEntity<?> destroy(@PathVariable Long id) {
        service.delete(id);
        return ResponseEntity.ok(ApiResponse.message("Academic year deleted successfully"));
    }

    @PostMapping("/{id}/set-current")
    @Operation(summary = "Make this the school's current academic year")
    public ResponseEntity<?> setCurrent(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                service.setCurrent(id), "Academic year set as current successfully"));
    }

    @PostMapping("/{id}/start-promotion")
    @Operation(summary = "Open the promotion period")
    public ResponseEntity<?> startPromotionPeriod(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                service.startPromotionPeriod(id), "Promotion period started successfully"));
    }

    @PostMapping("/{id}/complete")
    @Operation(summary = "Close the academic year")
    public ResponseEntity<?> complete(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                service.complete(id), "Academic year completed successfully"));
    }

    /**
     * {@code GET /api/academic-years/{id}/generate-next}.
     *
     * <p>A <em>preview</em>, not a create: it returns a proposed label and shifted
     * dates for the client to POST back. Note the source declares this as GET
     * despite it reading like a command.
     */
    @GetMapping("/{id}/generate-next")
    @Operation(summary = "Preview the next year's label and dates (does not create it)")
    public ResponseEntity<?> generateNext(@PathVariable Long id) {
        var proposal = service.generateNext(id);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("year_label", proposal.yearLabel());
        body.put("display_name", proposal.displayName());
        body.put("start_date", proposal.startDate());
        body.put("end_date", proposal.endDate());
        body.put("promotion_start_date", proposal.promotionStartDate());
        body.put("promotion_end_date", proposal.promotionEndDate());
        body.put("status", proposal.status());

        return ResponseEntity.ok(ApiResponse.success(
                body, "Next academic year generated successfully"));
    }

    /** Body for create and update. */
    public record AcademicYearRequest(
            @NotBlank(message = "The year label field is required.")
            @Size(max = 20, message = "The year label field must not be greater than 20 characters.")
            @JsonProperty("year_label") String yearLabel,

            @Size(max = 255) @JsonProperty("display_name") String displayName,

            @NotNull(message = "The start date field is required.")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            @JsonProperty("start_date") LocalDate startDate,

            @NotNull(message = "The end date field is required.")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            @JsonProperty("end_date") LocalDate endDate,

            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            @JsonProperty("promotion_start_date") LocalDate promotionStartDate,

            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            @JsonProperty("promotion_end_date") LocalDate promotionEndDate,

            @JsonProperty("is_current") Boolean current,

            @Pattern(regexp = "upcoming|active|promotion_period|completed",
                    message = "The selected status is invalid.")
            @JsonProperty("status") String status,

            @JsonProperty("settings") JsonNode settings
    ) {
        AcademicYearService.AcademicYearInput toInput() {
            return new AcademicYearService.AcademicYearInput(
                    yearLabel, displayName, startDate, endDate,
                    promotionStartDate, promotionEndDate, current, status, settings);
        }
    }

    private static String requestUrl(HttpServletRequest request) {
        StringBuffer url = request.getRequestURL();
        return url == null ? request.getRequestURI() : url.toString();
    }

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
