package com.schoolsaavy.academics.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.schoolsaavy.academics.service.AdmissionNumberService;
import com.schoolsaavy.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/** {@code /api/admission-number/*} — generation and format settings. */
@RestController
@RequestMapping("/api/admission-number")
@Tag(name = "Admission numbers")
public class AdmissionNumberController {

    private final AdmissionNumberService service;

    public AdmissionNumberController(AdmissionNumberService service) {
        this.service = service;
    }

    @GetMapping("/generate")
    @Operation(summary = "Generate the next admission number (not persisted)")
    public ResponseEntity<?> generate() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("admission_number", service.generate());
        return ResponseEntity.ok(ApiResponse.success(
                body, "Admission number generated successfully"));
    }

    @PostMapping("/generate-batch")
    @Operation(summary = "Generate several admission numbers at once")
    public ResponseEntity<?> generateBatch(@Valid @RequestBody GenerateBatchRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("admission_numbers", service.generateBatch(request.count()));
        body.put("count", request.count());
        return ResponseEntity.ok(ApiResponse.success(
                body, "Admission numbers generated successfully"));
    }

    @GetMapping("/check-availability")
    @Operation(summary = "Whether an admission number is free")
    public ResponseEntity<?> checkAvailability(
            @RequestParam("admission_number") String admissionNumber) {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("admission_number", admissionNumber);
        body.put("available", service.isAvailable(admissionNumber));
        return ResponseEntity.ok(ApiResponse.success(body, "Availability checked successfully"));
    }

    @GetMapping("/settings")
    @Operation(summary = "Current format settings, with a preview of the next number")
    public ResponseEntity<?> getSettings() {
        return ResponseEntity.ok(ApiResponse.success(
                service.settings(), "Settings retrieved successfully"));
    }

    @PutMapping("/settings")
    @Operation(summary = "Update admission-number format settings")
    public ResponseEntity<?> updateSettings(@Valid @RequestBody UpdateSettingsRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                service.updateSettings(request.prefix(), request.format(), request.startFrom(),
                        request.includeYear(), request.yearFormat(), request.padding()),
                "Settings updated successfully"));
    }

    /**
     * {@code POST /api/admission-number/migrate-existing}.
     *
     * <p>The source rewrites existing students' admission numbers into the current
     * format. Reported rather than performed: rewriting identifiers that appear on
     * printed records and in other systems is destructive and is not something to
     * run implicitly. See the open item in MIGRATION-MATRIX.md.
     */
    @PostMapping("/migrate-existing")
    @Operation(summary = "Report how many admission numbers do not match the current format")
    public ResponseEntity<?> migrateExisting() {
        return ResponseEntity.ok(ApiResponse.success(
                service.statistics(),
                "Admission number statistics retrieved. Bulk renumbering is not performed "
                        + "automatically — see MIGRATION-MATRIX.md."));
    }

    public record GenerateBatchRequest(
            @Min(value = 1, message = "The count field must be at least 1.")
            @Max(value = 500, message = "The count field must not be greater than 500.")
            @JsonProperty("count") int count
    ) {}

    public record UpdateSettingsRequest(
            @JsonProperty("prefix") String prefix,

            @Pattern(regexp = "sequential|year_sequential",
                    message = "The selected format is invalid.")
            @JsonProperty("format") String format,

            @Min(value = 1, message = "The start from field must be at least 1.")
            @JsonProperty("start_from") Integer startFrom,

            @JsonProperty("include_year") Boolean includeYear,

            @Pattern(regexp = "YYYY|YY", message = "The selected year format is invalid.")
            @JsonProperty("year_format") String yearFormat,

            @Min(value = 1, message = "The padding field must be at least 1.")
            @Max(value = 12, message = "The padding field must not be greater than 12.")
            @JsonProperty("padding") Integer padding
    ) {}
}
