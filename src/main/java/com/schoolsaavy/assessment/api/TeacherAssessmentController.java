package com.schoolsaavy.assessment.api;

import com.schoolsaavy.assessment.service.AssessmentResultService;
import com.schoolsaavy.assessment.service.AssessmentService;
import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.security.Roles;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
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

/**
 * {@code /api/teacher/assessments/*} — the teacher-scoped mirror.
 *
 * <p>Behind the role guard that D-005 corrects; these seven endpoints return 403
 * to every caller in the source.
 */
@RestController
@RequestMapping("/api/teacher/assessments")
@Tag(name = "Assessments (teacher)")
@PreAuthorize(Roles.TEACHER_OR_SCHOOL_ADMIN)
public class TeacherAssessmentController {

    private final AssessmentService assessmentService;
    private final AssessmentResultService resultService;

    public TeacherAssessmentController(AssessmentService assessmentService,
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
                LaravelPage.from(results, AssessmentController.url(request),
                        AssessmentController.query(request)),
                "Assessments retrieved successfully"));
    }

    @GetMapping("/dashboard")
    @Operation(summary = "The calling teacher's assessments")
    public ResponseEntity<?> dashboard(@AuthenticationPrincipal AuthenticatedUser principal,
                                       @RequestParam(value = "page", defaultValue = "1") int page,
                                       @RequestParam(value = "per_page", defaultValue = "15") int perPage) {
        return ResponseEntity.ok(ApiResponse.success(
                assessmentService.teacherDashboard(principal.userId(),
                        Math.max(page - 1, 0), Math.max(perPage, 1)),
                "Dashboard retrieved successfully"));
    }

    @PostMapping
    @Operation(summary = "Schedule an assessment")
    public ResponseEntity<?> store(@Valid @RequestBody AssessmentController.AssessmentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                assessmentService.create(request.toInput()), "Assessment created successfully"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an assessment")
    public ResponseEntity<?> update(@PathVariable Long id,
                                    @RequestBody AssessmentController.AssessmentRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                assessmentService.update(id, request.toInput()), "Assessment updated successfully"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete an assessment")
    public ResponseEntity<?> destroy(@PathVariable Long id) {
        assessmentService.delete(id);
        return ResponseEntity.ok(ApiResponse.message("Assessment deleted successfully"));
    }

    @GetMapping("/{id}/results")
    @Operation(summary = "All results for an assessment")
    public ResponseEntity<?> results(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                resultService.forAssessment(id), "Results retrieved successfully"));
    }

    @PostMapping("/{id}/results/bulk")
    @Operation(summary = "Enter a whole class's results")
    public ResponseEntity<?> bulkStoreResults(@PathVariable Long id,
                                              @Valid @RequestBody AssessmentController.BulkResultRequest request,
                                              @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(ApiResponse.success(
                resultService.upsertBulk(id, principal.userId(),
                        request.results().stream()
                                .map(AssessmentController.ResultRequest::toInput).toList()),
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
}
