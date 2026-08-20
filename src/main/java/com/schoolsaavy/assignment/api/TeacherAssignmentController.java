package com.schoolsaavy.assignment.api;

import com.schoolsaavy.assignment.service.AssignmentService;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * {@code /api/teacher/assignments/*} — the teacher-scoped mirror.
 *
 * <p>Behind the role guard that D-005 corrects; these seven endpoints return 403
 * to every caller in the source.
 */
@RestController
@RequestMapping("/api/teacher/assignments")
@Tag(name = "Assignments (teacher)")
@PreAuthorize(Roles.TEACHER_OR_SCHOOL_ADMIN)
public class TeacherAssignmentController {

    private final AssignmentService assignmentService;

    public TeacherAssignmentController(AssignmentService assignmentService) {
        this.assignmentService = assignmentService;
    }

    @GetMapping
    @Operation(summary = "Assignments for the caller's school")
    public ResponseEntity<?> index(@RequestParam(value = "page", defaultValue = "1") int page,
                                   @RequestParam(value = "per_page", defaultValue = "15") int perPage,
                                   HttpServletRequest request) {
        var results = assignmentService.list(Math.max(page - 1, 0), Math.max(perPage, 1));
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(results, AssignmentController.url(request),
                        AssignmentController.query(request)),
                "Assignments retrieved successfully"));
    }

    @PostMapping
    @Operation(summary = "Create an assignment")
    public ResponseEntity<?> store(@Valid @RequestBody AssignmentController.AssignmentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                assignmentService.create(request.toInput()), "Assignment created successfully"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an assignment")
    public ResponseEntity<?> update(@PathVariable Long id,
                                    @RequestBody AssignmentController.AssignmentRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                assignmentService.update(id, request.toInput()), "Assignment updated successfully"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete an assignment")
    public ResponseEntity<?> destroy(@PathVariable Long id) {
        assignmentService.delete(id);
        return ResponseEntity.ok(ApiResponse.message("Assignment deleted successfully"));
    }

    @GetMapping("/{id}/submission-overview")
    @Operation(summary = "Submission breakdown for an assignment")
    public ResponseEntity<?> submissionOverview(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                assignmentService.submissionOverview(id), "Overview retrieved successfully"));
    }

    /**
     * {@code POST /api/teacher/assignments/{submissionId}/grade}.
     *
     * <p>The path variable is a <b>submission</b> id, not an assignment id, despite
     * sitting under the assignments prefix — the source declares it that way and
     * clients depend on the URL shape.
     */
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
