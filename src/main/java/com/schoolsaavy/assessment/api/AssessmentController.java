package com.schoolsaavy.assessment.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.assessment.service.AssessmentResultService;
import com.schoolsaavy.assessment.service.AssessmentService;
import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** {@code /api/assessments/*}. */
@RestController
@RequestMapping("/api/assessments")
@Tag(name = "Assessments")
public class AssessmentController {

    static final String STATUS_PATTERN = "scheduled|in_progress|completed|results_published|cancelled";
    static final String RESULT_STATUS_PATTERN = "pass|fail|absent|exempted";

    private final AssessmentService assessmentService;
    private final AssessmentResultService resultService;

    public AssessmentController(AssessmentService assessmentService,
                                AssessmentResultService resultService) {
        this.assessmentService = assessmentService;
        this.resultService = resultService;
    }

    @GetMapping
    @Operation(summary = "Assessments for the caller's school")
    public ResponseEntity<?> index(@RequestParam(value = "page", defaultValue = "1") int page,
                                   @RequestParam(value = "per_page", defaultValue = "15") int perPage,
                                   HttpServletRequest request) {
        var results = assessmentService.list(Math.max(page - 1, 0), Math.max(perPage, 1));
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(results, url(request), query(request)),
                "Assessments retrieved successfully"));
    }

    @GetMapping("/upcoming")
    @Operation(summary = "Assessments still ahead")
    public ResponseEntity<?> upcoming(@RequestParam(value = "page", defaultValue = "1") int page,
                                      @RequestParam(value = "per_page", defaultValue = "15") int perPage,
                                      HttpServletRequest request) {
        var results = assessmentService.upcoming(Math.max(page - 1, 0), Math.max(perPage, 1));
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(results, url(request), query(request)),
                "Upcoming assessments retrieved successfully"));
    }

    @GetMapping("/completed")
    @Operation(summary = "Assessments that have finished")
    public ResponseEntity<?> completed(@RequestParam(value = "page", defaultValue = "1") int page,
                                       @RequestParam(value = "per_page", defaultValue = "15") int perPage,
                                       HttpServletRequest request) {
        var results = assessmentService.completed(Math.max(page - 1, 0), Math.max(perPage, 1));
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(results, url(request), query(request)),
                "Completed assessments retrieved successfully"));
    }

    @GetMapping("/statistics")
    @Operation(summary = "Assessment counts by status")
    public ResponseEntity<?> statistics() {
        return ResponseEntity.ok(ApiResponse.success(
                assessmentService.statistics(), "Statistics retrieved successfully"));
    }

    @GetMapping("/teacher-dashboard")
    @Operation(summary = "The calling teacher's assessments")
    public ResponseEntity<?> teacherDashboard(@AuthenticationPrincipal AuthenticatedUser principal,
                                              @RequestParam(value = "page", defaultValue = "1") int page,
                                              @RequestParam(value = "per_page", defaultValue = "15") int perPage) {
        return ResponseEntity.ok(ApiResponse.success(
                assessmentService.teacherDashboard(principal.userId(),
                        Math.max(page - 1, 0), Math.max(perPage, 1)),
                "Dashboard retrieved successfully"));
    }

    @GetMapping("/class/{classId}")
    @Operation(summary = "Assessments for a class")
    public ResponseEntity<?> byClass(@PathVariable Long classId,
                                     @RequestParam(value = "page", defaultValue = "1") int page,
                                     @RequestParam(value = "per_page", defaultValue = "15") int perPage,
                                     HttpServletRequest request) {
        var results = assessmentService.byClass(classId, Math.max(page - 1, 0), Math.max(perPage, 1));
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(results, url(request), query(request)),
                "Assessments retrieved successfully"));
    }

    @GetMapping("/subject/{subjectId}")
    @Operation(summary = "Assessments for a subject")
    public ResponseEntity<?> bySubject(@PathVariable Long subjectId,
                                       @RequestParam(value = "page", defaultValue = "1") int page,
                                       @RequestParam(value = "per_page", defaultValue = "15") int perPage,
                                       HttpServletRequest request) {
        var results = assessmentService.bySubject(subjectId, Math.max(page - 1, 0), Math.max(perPage, 1));
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(results, url(request), query(request)),
                "Assessments retrieved successfully"));
    }

    @GetMapping("/type/{typeId}")
    @Operation(summary = "Assessments of one type")
    public ResponseEntity<?> byType(@PathVariable Long typeId,
                                    @RequestParam(value = "page", defaultValue = "1") int page,
                                    @RequestParam(value = "per_page", defaultValue = "15") int perPage,
                                    HttpServletRequest request) {
        var results = assessmentService.byType(typeId, Math.max(page - 1, 0), Math.max(perPage, 1));
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(results, url(request), query(request)),
                "Assessments retrieved successfully"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "A single assessment")
    public ResponseEntity<?> show(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                assessmentService.get(id), "Assessment retrieved successfully"));
    }

    @GetMapping("/{id}/results")
    @Operation(summary = "All results for an assessment")
    public ResponseEntity<?> results(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                resultService.forAssessment(id), "Results retrieved successfully"));
    }

    @GetMapping("/{id}/statistics")
    @Operation(summary = "Marks distribution for an assessment")
    public ResponseEntity<?> assessmentStatistics(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                assessmentService.assessmentStatistics(id), "Statistics retrieved successfully"));
    }

    @PostMapping
    @Operation(summary = "Schedule an assessment")
    public ResponseEntity<?> store(@Valid @RequestBody AssessmentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                assessmentService.create(request.toInput()), "Assessment created successfully"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an assessment")
    public ResponseEntity<?> update(@PathVariable Long id, @RequestBody AssessmentRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                assessmentService.update(id, request.toInput()), "Assessment updated successfully"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete an assessment")
    public ResponseEntity<?> destroy(@PathVariable Long id) {
        assessmentService.delete(id);
        return ResponseEntity.ok(ApiResponse.message("Assessment deleted successfully"));
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "Set an assessment's status explicitly")
    public ResponseEntity<?> updateStatus(@PathVariable Long id,
                                          @Valid @RequestBody StatusRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                assessmentService.updateStatus(id, request.status()),
                "Assessment status updated successfully"));
    }

    @PostMapping("/{id}/results")
    @Operation(summary = "Enter one student's result")
    public ResponseEntity<?> storeResult(@PathVariable Long id,
                                         @Valid @RequestBody ResultRequest request,
                                         @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                resultService.upsert(id, principal.userId(), request.toInput()),
                "Result saved successfully"));
    }

    @PostMapping("/{id}/results/bulk")
    @Operation(summary = "Enter a whole class's results")
    public ResponseEntity<?> bulkStoreResults(@PathVariable Long id,
                                              @Valid @RequestBody BulkResultRequest request,
                                              @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(ApiResponse.success(
                resultService.upsertBulk(id, principal.userId(),
                        request.results().stream().map(ResultRequest::toInput).toList()),
                "Results saved successfully"));
    }

    @PatchMapping("/{id}/publish-results")
    @Operation(summary = "Publish every result for an assessment")
    public ResponseEntity<?> publishResults(@PathVariable Long id,
                                            @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(ApiResponse.success(
                assessmentService.publishResults(id, principal.userId()),
                "Results published successfully"));
    }

    // --- request bodies ------------------------------------------------------

    public record AssessmentRequest(
            @NotNull(message = "The assessment type id field is required.")
            @JsonProperty("assessment_type_id") Long assessmentTypeId,

            @NotNull(message = "The class id field is required.")
            @JsonProperty("class_id") Long classId,

            @NotNull(message = "The subject id field is required.")
            @JsonProperty("subject_id") Long subjectId,

            @NotNull(message = "The teacher id field is required.")
            @JsonProperty("teacher_id") Long teacherId,

            @NotBlank(message = "The title field is required.")
            @JsonProperty("title") String title,

            @JsonProperty("code") String code,
            @JsonProperty("description") String description,

            @NotNull(message = "The assessment date field is required.")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            @JsonProperty("assessment_date") LocalDate assessmentDate,

            @NotNull(message = "The start time field is required.")
            @DateTimeFormat(pattern = "HH:mm[:ss]")
            @JsonProperty("start_time") LocalTime startTime,

            @NotNull(message = "The end time field is required.")
            @DateTimeFormat(pattern = "HH:mm[:ss]")
            @JsonProperty("end_time") LocalTime endTime,

            @Min(0) @JsonProperty("duration_minutes") Integer durationMinutes,

            @NotNull(message = "The total marks field is required.")
            @Min(value = 0, message = "The total marks field must be at least 0.")
            @JsonProperty("total_marks") Integer totalMarks,

            @NotNull(message = "The passing marks field is required.")
            @Min(value = 0, message = "The passing marks field must be at least 0.")
            @JsonProperty("passing_marks") Integer passingMarks,

            @JsonProperty("marking_scheme") JsonNode markingScheme,
            @JsonProperty("syllabus_covered") String syllabusCovered,
            @JsonProperty("topics") JsonNode topics,
            @JsonProperty("instructions") JsonNode instructions,

            @Pattern(regexp = STATUS_PATTERN, message = "The selected status is invalid.")
            @JsonProperty("status") String status,

            @JsonProperty("academic_year") String academicYear,
            @JsonProperty("term") String term,
            @JsonProperty("is_active") Boolean active,
            @JsonProperty("custom_fields") JsonNode customFields
    ) {
        AssessmentService.AssessmentInput toInput() {
            return new AssessmentService.AssessmentInput(assessmentTypeId, classId, subjectId,
                    teacherId, title, code, description, assessmentDate, startTime, endTime,
                    durationMinutes, totalMarks, passingMarks, markingScheme, syllabusCovered,
                    topics, instructions, status, academicYear, term, active, customFields);
        }
    }

    public record StatusRequest(
            @NotBlank(message = "The status field is required.")
            @Pattern(regexp = STATUS_PATTERN, message = "The selected status is invalid.")
            @JsonProperty("status") String status
    ) {}

    public record ResultRequest(
            @NotNull(message = "The student id field is required.")
            @JsonProperty("student_id") Long studentId,

            @JsonProperty("marks_obtained") BigDecimal marksObtained,
            @JsonProperty("grade") String grade,
            @JsonProperty("remarks") String remarks,
            @JsonProperty("section_wise_marks") JsonNode sectionWiseMarks,
            @JsonProperty("is_absent") Boolean absent,
            @JsonProperty("absence_reason") String absenceReason,

            @Pattern(regexp = RESULT_STATUS_PATTERN, message = "The selected result status is invalid.")
            @JsonProperty("result_status") String resultStatus
    ) {
        AssessmentResultService.ResultInput toInput() {
            return new AssessmentResultService.ResultInput(studentId, marksObtained, grade,
                    remarks, sectionWiseMarks, absent, absenceReason, resultStatus);
        }
    }

    public record BulkResultRequest(
            @NotEmpty(message = "The results field is required.")
            @Valid
            @JsonProperty("results") List<ResultRequest> results
    ) {}

    static String url(HttpServletRequest request) {
        StringBuffer u = request.getRequestURL();
        return u == null ? request.getRequestURI() : u.toString();
    }

    static Map<String, String> query(HttpServletRequest request) {
        Map<String, String> params = new LinkedHashMap<>();
        request.getParameterMap().forEach((k, v) -> {
            if (!"page".equals(k) && v != null && v.length > 0) {
                params.put(k, v[0]);
            }
        });
        return params;
    }
}
