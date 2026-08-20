package com.schoolsaavy.dashboard.api;

import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.cache.ApiCache;
import com.schoolsaavy.dashboard.service.StudentPerformanceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.Map;

/**
 * {@code /api/student-performance/*} and {@code /api/class-performance/*}.
 *
 * <p>Every endpoint here reads a child's attendance, assignment and assessment
 * record. The source's equivalents open with an unscoped
 * {@code Student::findOrFail($studentId)} — see A58 in
 * {@code StudentPerformanceService}. All lookups here are tenant-scoped.
 *
 * <p>{@code month} and {@code year} default to the current month, matching the
 * source's {@code Carbon::now()} defaults.
 */
@RestController
@Tag(name = "Student performance")
public class StudentPerformanceController {

    private final StudentPerformanceService performance;

    public StudentPerformanceController(StudentPerformanceService performance) {
        this.performance = performance;
    }

    @GetMapping("/api/student-performance/{studentId}/report")
    @ApiCache(ttlSeconds = 180, varyBySchool = true, tags = {"performance"})
    @Operation(summary = "One student's attendance, assignments and assessments for a month")
    public ResponseEntity<ApiResponse<Map<String, Object>>> report(
            @PathVariable Long studentId,
            @RequestParam(required = false) Integer month,
            @RequestParam(required = false) Integer year) {

        return ResponseEntity.ok(ApiResponse.success(
                performance.report(studentId, monthOr(month), yearOr(year)),
                "Performance report retrieved successfully"));
    }

    /**
     * How a student compares to their class.
     *
     * <p>Returns the student's figures, the class mean and their rank — not other
     * children's names or scores.
     */
    @GetMapping("/api/student-performance/{studentId}/class-comparison")
    @ApiCache(ttlSeconds = 180, varyBySchool = true, tags = {"performance"})
    @Operation(summary = "A student's standing relative to their class")
    public ResponseEntity<ApiResponse<Map<String, Object>>> classComparison(
            @PathVariable Long studentId,
            @RequestParam(required = false) Integer month,
            @RequestParam(required = false) Integer year) {

        return ResponseEntity.ok(ApiResponse.success(
                performance.classComparison(studentId, monthOr(month), yearOr(year)),
                "Class performance comparison retrieved successfully"));
    }

    @GetMapping("/api/class-performance/{classId}/analytics")
    @ApiCache(ttlSeconds = 180, varyBySchool = true, tags = {"performance"})
    @Operation(summary = "Every student's figures for one class")
    public ResponseEntity<ApiResponse<Map<String, Object>>> classAnalytics(
            @PathVariable Long classId,
            @RequestParam(required = false) Integer month,
            @RequestParam(required = false) Integer year) {

        return ResponseEntity.ok(ApiResponse.success(
                performance.classAnalytics(classId, monthOr(month), yearOr(year)),
                "Class performance analytics retrieved successfully"));
    }

    /** Defaults to the current month, as the source's {@code Carbon::now()} does. */
    private static int monthOr(Integer month) {
        if (month == null) {
            return LocalDate.now().getMonthValue();
        }
        if (month < 1 || month > 12) {
            throw com.schoolsaavy.common.exception.ApiExceptions.Validation.of(
                    "month", "The month field must be between 1 and 12.");
        }
        return month;
    }

    private static int yearOr(Integer year) {
        if (year == null) {
            return LocalDate.now().getYear();
        }
        // A wide but finite range: a typo like 20255 should be refused rather than
        // silently returning an empty report the caller reads as "no activity".
        if (year < 2000 || year > LocalDate.now().getYear() + 1) {
            throw com.schoolsaavy.common.exception.ApiExceptions.Validation.of(
                    "year", "The year field is out of range.");
        }
        return year;
    }
}
