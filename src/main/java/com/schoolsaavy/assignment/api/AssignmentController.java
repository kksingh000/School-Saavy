package com.schoolsaavy.assignment.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.assignment.service.AssignmentService;
import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** {@code /api/assignments/*}. */
@RestController
@RequestMapping("/api/assignments")
@Tag(name = "Assignments")
public class AssignmentController {

    static final String TYPE_PATTERN = "homework|project|quiz|classwork|assessment";
    static final String STATUS_PATTERN = "draft|published|completed|graded";

    private final AssignmentService assignmentService;

    public AssignmentController(AssignmentService assignmentService) {
        this.assignmentService = assignmentService;
    }

    @GetMapping
    @Operation(summary = "Assignments for the caller's school")
    public ResponseEntity<?> index(@RequestParam(value = "page", defaultValue = "1") int page,
                                   @RequestParam(value = "per_page", defaultValue = "15") int perPage,
                                   HttpServletRequest request) {
        var results = assignmentService.list(Math.max(page - 1, 0), Math.max(perPage, 1));
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(results, url(request), query(request)),
                "Assignments retrieved successfully"));
    }

    @GetMapping("/statistics")
    @Operation(summary = "Assignment counts for the caller's school")
    public ResponseEntity<?> statistics() {
        return ResponseEntity.ok(ApiResponse.success(
                assignmentService.statistics(), "Statistics retrieved successfully"));
    }

    @GetMapping("/teacher-dashboard")
    @Operation(summary = "The calling teacher's assignment counts by status")
    public ResponseEntity<?> teacherDashboard(@AuthenticationPrincipal AuthenticatedUser principal) {
        return ResponseEntity.ok(ApiResponse.success(
                assignmentService.teacherDashboard(principal.userId()),
                "Dashboard retrieved successfully"));
    }

    @GetMapping("/type/{type}")
    @Operation(summary = "Assignments of one type")
    public ResponseEntity<?> byType(@PathVariable String type,
                                    @RequestParam(value = "page", defaultValue = "1") int page,
                                    @RequestParam(value = "per_page", defaultValue = "15") int perPage,
                                    HttpServletRequest request) {
        var results = assignmentService.byType(type, Math.max(page - 1, 0), Math.max(perPage, 1));
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(results, url(request), query(request)),
                "Assignments retrieved successfully"));
    }

    @GetMapping("/class/{classId}/upcoming")
    @Operation(summary = "Work due for a class in the next N days")
    public ResponseEntity<?> upcomingByClass(@PathVariable Long classId,
                                             @RequestParam(value = "days", defaultValue = "7") int days) {
        return ResponseEntity.ok(ApiResponse.success(
                assignmentService.upcomingForClass(classId, days),
                "Upcoming assignments retrieved successfully"));
    }

    @GetMapping("/class/{classId}")
    @Operation(summary = "Assignments for a class")
    public ResponseEntity<?> byClass(@PathVariable Long classId,
                                     @RequestParam(value = "page", defaultValue = "1") int page,
                                     @RequestParam(value = "per_page", defaultValue = "15") int perPage,
                                     HttpServletRequest request) {
        var results = assignmentService.byClass(classId, Math.max(page - 1, 0), Math.max(perPage, 1));
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(results, url(request), query(request)),
                "Assignments retrieved successfully"));
    }

    @GetMapping("/student/{studentId}")
    @Operation(summary = "Assignments visible to one student")
    public ResponseEntity<?> studentAssignments(@PathVariable Long studentId) {
        return ResponseEntity.ok(ApiResponse.success(
                assignmentService.forStudent(studentId), "Assignments retrieved successfully"));
    }

    @GetMapping("/{id}/submission-overview")
    @Operation(summary = "Submission breakdown for an assignment")
    public ResponseEntity<?> submissionOverview(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                assignmentService.submissionOverview(id), "Overview retrieved successfully"));
    }

    @GetMapping("/{assignmentId}/student/{studentId}/submission")
    @Operation(summary = "One student's submission for an assignment")
    public ResponseEntity<?> submissionDetail(@PathVariable Long assignmentId,
                                              @PathVariable Long studentId) {
        return ResponseEntity.ok(ApiResponse.success(
                assignmentService.studentSubmission(assignmentId, studentId),
                "Submission retrieved successfully"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "A single assignment")
    public ResponseEntity<?> show(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.success(
                assignmentService.get(id), "Assignment retrieved successfully"));
    }

    @PostMapping
    @Operation(summary = "Create an assignment")
    public ResponseEntity<?> store(@Valid @RequestBody AssignmentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                assignmentService.create(request.toInput()), "Assignment created successfully"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an assignment")
    public ResponseEntity<?> update(@PathVariable Long id, @RequestBody AssignmentRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                assignmentService.update(id, request.toInput()), "Assignment updated successfully"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete an assignment and its submissions")
    public ResponseEntity<?> destroy(@PathVariable Long id) {
        assignmentService.delete(id);
        return ResponseEntity.ok(ApiResponse.message("Assignment deleted successfully"));
    }

    @PostMapping("/{id}/submit")
    @Operation(summary = "Record a student's submission")
    public ResponseEntity<?> submit(@PathVariable Long id,
                                    @Valid @RequestBody SubmitRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                assignmentService.submit(id, request.studentId(), request.content(), request.attachments()),
                "Assignment submitted successfully"));
    }

    // --- request bodies ------------------------------------------------------

    public record AssignmentRequest(
            @NotNull(message = "The class id field is required.")
            @JsonProperty("class_id") Long classId,

            @NotNull(message = "The subject id field is required.")
            @JsonProperty("subject_id") Long subjectId,

            @NotNull(message = "The teacher id field is required.")
            @JsonProperty("teacher_id") Long teacherId,

            @NotBlank(message = "The title field is required.")
            @Size(max = 255, message = "The title field must not be greater than 255 characters.")
            @JsonProperty("title") String title,

            @JsonProperty("description") String description,
            @JsonProperty("instructions") String instructions,

            @Pattern(regexp = TYPE_PATTERN, message = "The selected type is invalid.")
            @JsonProperty("type") String type,

            @Pattern(regexp = STATUS_PATTERN, message = "The selected status is invalid.")
            @JsonProperty("status") String status,

            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            @JsonProperty("assigned_date") LocalDate assignedDate,

            @NotNull(message = "The due date field is required.")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            @JsonProperty("due_date") LocalDate dueDate,

            @DateTimeFormat(pattern = "HH:mm[:ss]")
            @JsonProperty("due_time") LocalTime dueTime,

            @Min(value = 0, message = "The max marks field must be at least 0.")
            @JsonProperty("max_marks") Integer maxMarks,

            @JsonProperty("attachments") JsonNode attachments,
            @JsonProperty("allow_late_submission") Boolean allowLateSubmission,
            @JsonProperty("grading_criteria") String gradingCriteria,
            @JsonProperty("is_active") Boolean active
    ) {
        AssignmentService.AssignmentInput toInput() {
            return new AssignmentService.AssignmentInput(classId, subjectId, teacherId, title,
                    description, instructions, type, status, assignedDate, dueDate, dueTime,
                    maxMarks, attachments, allowLateSubmission, gradingCriteria, active);
        }
    }

    public record SubmitRequest(
            @NotNull(message = "The student id field is required.")
            @JsonProperty("student_id") Long studentId,
            @JsonProperty("content") String content,
            @JsonProperty("attachments") JsonNode attachments
    ) {}

    /** Shared by the submission endpoints in both this and the teacher controller. */
    public record GradeRequest(
            @JsonProperty("marks_obtained") BigDecimal marks,
            @JsonProperty("teacher_feedback") String feedback,
            @JsonProperty("grading_details") JsonNode gradingDetails
    ) {
        public AssignmentService.GradeInput toInput() {
            return new AssignmentService.GradeInput(marks, feedback, gradingDetails);
        }
    }

    public record ReturnRequest(
            @NotBlank(message = "The feedback field is required.")
            @JsonProperty("feedback") String feedback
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
