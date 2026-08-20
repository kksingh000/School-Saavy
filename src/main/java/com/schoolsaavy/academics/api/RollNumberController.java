package com.schoolsaavy.academics.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.schoolsaavy.academics.service.RollNumberService;
import com.schoolsaavy.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code /api/roll-number/*} — roll-number allocation within a class.
 *
 * <p>{@code class_id} is a query parameter rather than a path segment, matching
 * the source. Missing it yields 422, not 404.
 */
@RestController
@RequestMapping("/api/roll-number")
@Tag(name = "Roll numbers")
public class RollNumberController {

    private final RollNumberService service;

    public RollNumberController(RollNumberService service) {
        this.service = service;
    }

    @GetMapping("/next")
    @Operation(summary = "Next free roll number in a class")
    public ResponseEntity<?> getNext(@RequestParam("class_id") Long classId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("class_id", classId);
        body.put("next_roll_number", service.next(classId));
        return ResponseEntity.ok(ApiResponse.success(body, "Roll number retrieved successfully"));
    }

    @GetMapping("/available")
    @Operation(summary = "Free roll numbers, including gaps left by departed students")
    public ResponseEntity<?> getAvailable(
            @RequestParam("class_id") Long classId,
            @RequestParam(value = "limit", defaultValue = "50") int limit) {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("class_id", classId);
        body.put("available_roll_numbers", service.available(classId, Math.min(Math.max(limit, 1), 500)));
        return ResponseEntity.ok(ApiResponse.success(body, "Available roll numbers retrieved successfully"));
    }

    @GetMapping("/check-availability")
    @Operation(summary = "Whether a roll number is free in a class")
    public ResponseEntity<?> checkAvailability(
            @RequestParam("class_id") Long classId,
            @RequestParam("roll_number") int rollNumber) {

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("class_id", classId);
        body.put("roll_number", rollNumber);
        body.put("available", service.isAvailable(classId, rollNumber));
        return ResponseEntity.ok(ApiResponse.success(body, "Availability checked successfully"));
    }

    @GetMapping("/statistics")
    @Operation(summary = "Roll-number allocation statistics for a class")
    public ResponseEntity<?> getStatistics(@RequestParam("class_id") Long classId) {
        return ResponseEntity.ok(ApiResponse.success(
                service.statistics(classId), "Statistics retrieved successfully"));
    }

    @PostMapping("/generate-bulk")
    @Operation(summary = "Reserve a contiguous block of roll numbers")
    public ResponseEntity<?> generateBulk(@Valid @RequestBody GenerateBulkRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("class_id", request.classId());
        body.put("roll_numbers", service.generateBulk(request.classId(), request.count()));
        body.put("count", request.count());
        return ResponseEntity.ok(ApiResponse.success(body, "Roll numbers generated successfully"));
    }

    public record GenerateBulkRequest(
            @NotNull(message = "The class id field is required.")
            @JsonProperty("class_id") Long classId,

            @Min(value = 1, message = "The count field must be at least 1.")
            @Max(value = 500, message = "The count field must not be greater than 500.")
            @JsonProperty("count") int count
    ) {}
}
