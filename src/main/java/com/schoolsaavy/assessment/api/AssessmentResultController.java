package com.schoolsaavy.assessment.api;

import com.schoolsaavy.assessment.service.AssessmentResultService;
import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code /api/assessment-results/*} — operations keyed by result id.
 *
 * <p>Entry happens under {@code /api/assessments/{id}/results}; this prefix covers
 * reading, amending and publishing an individual result.
 */
@RestController
@RequestMapping("/api/assessment-results")
@Tag(name = "Assessment results")
public class AssessmentResultController {

    private final AssessmentResultService resultService;

    public AssessmentResultController(AssessmentResultService resultService) {
        this.resultService = resultService;
    }

    @GetMapping("/{id}")
    @Operation(summary = "A single result")
    public ResponseEntity<?> show(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                resultService.get(id), "Result retrieved successfully"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Amend a result")
    public ResponseEntity<?> update(@PathVariable Long id,
                                    @Valid @RequestBody AssessmentController.ResultRequest request,
                                    @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(ApiResponse.success(
                resultService.update(id, principal.userId(), request.toInput()),
                "Result updated successfully"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a result")
    public ResponseEntity<?> destroy(@PathVariable Long id) {
        resultService.delete(id);
        return ResponseEntity.ok(ApiResponse.message("Result deleted successfully"));
    }

    @PatchMapping("/{id}/publish")
    @Operation(summary = "Publish a single result")
    public ResponseEntity<?> publish(@PathVariable Long id,
                                     @AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(ApiResponse.success(
                resultService.publish(id, principal.userId()), "Result published successfully"));
    }

    /**
     * {@code GET /api/assessment-results/student/{studentId}}.
     *
     * <p>Published results only — a teacher part-way through entering marks must
     * not leak partial results to parents.
     */
    @GetMapping("/student/{studentId}")
    @Operation(summary = "A student's published results")
    public ResponseEntity<?> forStudent(@PathVariable Long studentId) {
        return ResponseEntity.ok(ApiResponse.success(
                resultService.forStudent(studentId), "Results retrieved successfully"));
    }

    @GetMapping("/student/{studentId}/subject/{subjectId}")
    @Operation(summary = "A student's published results in one subject")
    public ResponseEntity<?> forStudentAndSubject(@PathVariable Long studentId,
                                                  @PathVariable Long subjectId) {
        return ResponseEntity.ok(ApiResponse.success(
                resultService.forStudentAndSubject(studentId, subjectId),
                "Results retrieved successfully"));
    }
}
