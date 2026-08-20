package com.schoolsaavy.assignment.api;

import com.schoolsaavy.assignment.service.AssignmentService;
import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code /api/assignment-submissions/*} — grading actions on an existing submission.
 *
 * <p>Separate from {@link AssignmentController} because the source routes these
 * under their own prefix, keyed by <em>submission</em> id rather than assignment id.
 */
@RestController
@RequestMapping("/api/assignment-submissions")
@Tag(name = "Assignment submissions")
public class AssignmentSubmissionController {

    private final AssignmentService assignmentService;

    public AssignmentSubmissionController(AssignmentService assignmentService) {
        this.assignmentService = assignmentService;
    }

    @PostMapping("/{submissionId}/grade")
    @Operation(summary = "Grade a submission")
    public ResponseEntity<?> grade(@PathVariable Long submissionId,
                                   @Valid @RequestBody AssignmentController.GradeRequest request,
                                   @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.ok(ApiResponse.success(
                assignmentService.grade(submissionId, principal.userId(), request.toInput()),
                "Submission graded successfully"));
    }

    @PostMapping("/{submissionId}/return-for-revision")
    @Operation(summary = "Send a submission back for revision")
    public ResponseEntity<?> returnForRevision(
            @PathVariable Long submissionId,
            @Valid @RequestBody AssignmentController.ReturnRequest request) {

        return ResponseEntity.ok(ApiResponse.success(
                assignmentService.returnForRevision(submissionId, request.feedback()),
                "Submission returned for revision"));
    }
}
