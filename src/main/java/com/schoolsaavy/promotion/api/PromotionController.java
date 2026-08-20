package com.schoolsaavy.promotion.api;

import com.schoolsaavy.common.security.AuthenticatedUser;
import com.schoolsaavy.common.web.ApiResponse;
import com.schoolsaavy.common.web.LaravelPage;
import com.schoolsaavy.common.web.RequestPagination;
import com.schoolsaavy.common.web.cache.ApiCache;
import com.schoolsaavy.promotion.service.PromotionApplicationService;
import com.schoolsaavy.promotion.service.PromotionBatchService;
import com.schoolsaavy.promotion.service.PromotionCriteriaService;
import com.schoolsaavy.promotion.service.PromotionReadinessService;
import com.schoolsaavy.promotion.service.PromotionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * {@code /api/promotions/*} — evaluating students for the next year.
 *
 * <p>These endpoints decide whether children repeat a year, so every write path
 * records who made the call: the evaluator on an automatic run, the approver on a
 * manual override, both taken from the security principal rather than the body.
 *
 * <p>The source caches the read endpoints — 300s for criteria, 180s for
 * statistics and listings — via its {@code api.cache} middleware. Reproduced with
 * {@code @ApiCache}, except for batch progress, which the source deliberately
 * leaves uncached for live updates.
 */
@RestController
@RequestMapping("/api/promotions")
@Tag(name = "Promotions")
public class PromotionController {

    private final PromotionService promotions;
    private final PromotionBatchService batches;
    private final PromotionApplicationService applications;
    private final PromotionReadinessService readiness;
    private final PromotionCriteriaService criteriaService;

    public PromotionController(PromotionService promotions,
                               PromotionBatchService batches,
                               PromotionApplicationService applications,
                               PromotionReadinessService readiness,
                               PromotionCriteriaService criteriaService) {
        this.promotions = promotions;
        this.batches = batches;
        this.applications = applications;
        this.readiness = readiness;
        this.criteriaService = criteriaService;
    }

    // --- pre-flight checks ---------------------------------------------------

    /**
     * Whether the school is configured well enough to run promotions.
     *
     * <p>Promotion moves every child at once and is awkward to undo, so this exists
     * to surface what is missing before anyone presses the button.
     */
    @GetMapping("/readiness/{academicYearId}")
    @Operation(summary = "Check whether the school is ready to run promotions")
    public ResponseEntity<ApiResponse<PromotionReadinessService.Readiness>> checkReadiness(
            @PathVariable Long academicYearId) {

        return ResponseEntity.ok(ApiResponse.success(
                readiness.check(academicYearId), "Promotion readiness check completed"));
    }

    /**
     * Looks for promotion data that contradicts itself.
     *
     * <p>All four checks are implemented — the source declares four categories and
     * populates one, reporting clean for three problems it never looks at (A56).
     */
    @GetMapping("/consistency/{academicYearId}")
    @Operation(summary = "Find promotion records that contradict enrolment data")
    public ResponseEntity<ApiResponse<java.util.Map<String, Object>>> checkConsistency(
            @PathVariable Long academicYearId) {

        return ResponseEntity.ok(ApiResponse.success(
                readiness.consistency(academicYearId), "Data consistency check completed"));
    }

    public record BulkEvaluateBody(
            @NotNull(message = "The academic year id field is required.") Long academic_year_id,
            String batch_name,
            String description,
            List<Long> class_ids,
            List<Long> target_class_ids
    ) {
        PromotionBatchService.StartInput toInput() {
            return new PromotionBatchService.StartInput(
                    academic_year_id, batch_name, description, class_ids, target_class_ids);
        }
    }

    public record ApplyBody(
            @NotNull(message = "The academic year id field is required.") Long academic_year_id,
            List<Long> promotion_ids
    ) {}

    /**
     * {@code storeCriteria}'s body.
     *
     * <p>Only the two identifying fields are mandatory; every threshold has a column
     * default, so an admin can configure a class at the standard bar and adjust one
     * number later without restating the rest.
     */
    public record CriteriaBody(
            @NotNull(message = "The from class id field is required.") Long from_class_id,
            @NotNull(message = "The academic year id field is required.") Long academic_year_id,
            Long to_class_id,
            java.math.BigDecimal minimum_attendance_percentage,
            java.math.BigDecimal minimum_assignment_average,
            java.math.BigDecimal minimum_assessment_average,
            java.math.BigDecimal minimum_overall_percentage,
            Map<String, java.math.BigDecimal> promotion_weightages,
            Integer minimum_attendance_days,
            Integer maximum_disciplinary_actions,
            Boolean require_parent_meeting,
            java.math.BigDecimal grace_marks_allowed,
            Boolean allow_conditional_promotion,
            Boolean has_remedial_option,
            List<Long> remedial_subjects,
            Boolean is_active
    ) {
        PromotionCriteriaService.CriteriaInput toInput() {
            return new PromotionCriteriaService.CriteriaInput(
                    from_class_id, to_class_id, academic_year_id,
                    minimum_attendance_percentage, minimum_assignment_average,
                    minimum_assessment_average, minimum_overall_percentage,
                    promotion_weightages, minimum_attendance_days,
                    maximum_disciplinary_actions, require_parent_meeting,
                    grace_marks_allowed, allow_conditional_promotion,
                    has_remedial_option, remedial_subjects, is_active);
        }
    }

    public record EvaluateBody(
            @NotNull(message = "The student id field is required.") Long student_id,
            @NotNull(message = "The academic year id field is required.") Long academic_year_id,
            List<Long> target_class_ids
    ) {}

    public record OverrideBody(
            @NotNull(message = "The promotion status field is required.") String promotion_status,
            Long to_class_id,

            @NotNull(message = "The override reason field is required.")
            @Size(max = 1000, message = "The override reason field must not be greater than 1000 characters.")
            String override_reason
    ) {}

    // --- criteria ------------------------------------------------------------

    @GetMapping("/criteria/{academicYearId}")
    @ApiCache(ttlSeconds = 300, varyBySchool = true, tags = {"promotions"})
    @Operation(summary = "Promotion criteria configured for an academic year")
    public ResponseEntity<ApiResponse<LaravelPage<PromotionCriteriaService.CriteriaResponse>>> criteria(
            @PathVariable Long academicYearId,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "per_page", defaultValue = "15") int perPage,
            HttpServletRequest request) {

        var result = criteriaService.list(academicYearId, page - 1, perPage);
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Promotion criteria retrieved successfully"));
    }

    /**
     * Creates or updates the criteria for a class in a year.
     *
     * <p>An upsert on the unique key — an admin adjusting a class threshold twice
     * should not hit a constraint violation the second time.
     *
     * <p>Validates weightings sum to 100 and thresholds fall in 0-100, which the
     * source does not (A44).
     */
    @PostMapping("/criteria")
    @Operation(summary = "Create or update promotion criteria for a class")
    public ResponseEntity<ApiResponse<PromotionCriteriaService.CriteriaResponse>> storeCriteria(
            @Valid @RequestBody CriteriaBody body) {

        return ResponseEntity.ok(ApiResponse.success(
                criteriaService.save(body.toInput()), "Promotion criteria saved successfully"));
    }

    @GetMapping("/criteria/detail/{id}")
    @Operation(summary = "Get one criteria row")
    public ResponseEntity<ApiResponse<PromotionCriteriaService.CriteriaResponse>> showCriteria(
            @PathVariable Long id) {

        return ResponseEntity.ok(ApiResponse.success(
                criteriaService.get(id), "Promotion criteria retrieved successfully"));
    }

    /**
     * Deactivates a criteria row.
     *
     * <p>Not a delete: an existing promotion records the verdict but not the rule
     * behind it, so removing the criteria would make past decisions unexplainable.
     */
    @DeleteMapping("/criteria/{id}")
    @Operation(summary = "Deactivate promotion criteria")
    public ResponseEntity<ApiResponse<Object>> deactivateCriteria(@PathVariable Long id) {
        criteriaService.deactivate(id);
        return ResponseEntity.ok(ApiResponse.success(null, "Promotion criteria deactivated"));
    }

    // --- evaluation ----------------------------------------------------------

    @PostMapping("/evaluate-student")
    @Operation(summary = "Evaluate one student against their class's promotion criteria")
    public ResponseEntity<ApiResponse<PromotionService.PromotionResponse>> evaluateStudent(
            @Valid @RequestBody EvaluateBody body,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.ok(ApiResponse.success(
                promotions.evaluateStudent(body.student_id(), body.academic_year_id(),
                        principal == null ? null : principal.userId(), body.target_class_ids()),
                "Student evaluated successfully"));
    }

    /**
     * Evaluates many students in one run.
     *
     * <p>Synchronous, unlike the source's queued job — see {@code PromotionBatchService}.
     * The batch row is written before the run starts, so a client that times out can
     * still follow progress through {@code /batches/{id}/progress}.
     */
    @PostMapping("/bulk-evaluate")
    @Operation(summary = "Evaluate a class, several classes, or a whole school")
    public ResponseEntity<ApiResponse<PromotionBatchService.BatchResponse>> bulkEvaluate(
            @Valid @RequestBody BulkEvaluateBody body,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.ok(ApiResponse.success(
                batches.start(body.toInput(), principal.userId()),
                "Bulk evaluation completed successfully"));
    }

    /**
     * Moves promoted students into their new classes.
     *
     * <p><b>Irreversible in practice.</b> Undoing it means reconstructing roll
     * numbers by hand, so it is a separate, explicit call rather than something
     * evaluation does implicitly.
     */
    @PostMapping("/apply-promotions")
    @Operation(summary = "Enact recorded promotions by moving students into their new classes")
    public ResponseEntity<ApiResponse<PromotionApplicationService.ApplicationReport>> applyPromotions(
            @Valid @RequestBody ApplyBody body,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.ok(ApiResponse.success(
                applications.applyAll(body.academic_year_id(), body.promotion_ids(),
                        principal.userId()),
                "Promotions applied successfully"));
    }

    // --- batches -------------------------------------------------------------

    @GetMapping("/batches/{academicYearId}")
    @ApiCache(ttlSeconds = 180, varyBySchool = true, tags = {"promotions"})
    @Operation(summary = "Promotion batches for an academic year")
    public ResponseEntity<ApiResponse<LaravelPage<PromotionBatchService.BatchResponse>>> batches(
            @PathVariable Long academicYearId,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "per_page", defaultValue = "15") int perPage,
            HttpServletRequest request) {

        var result = batches.list(academicYearId, page - 1, perPage);
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Promotion batches retrieved successfully"));
    }

    /**
     * Live progress for one batch.
     *
     * <p>Deliberately uncached, as in the source — a cached progress bar is worse
     * than none.
     *
     * <p>Note the path shape: {@code /batches/{academicYearId}} and
     * {@code /batches/{batchId}/progress} differ in segment count, so they do not
     * collide despite both starting {@code /batches/{...}}.
     */
    @GetMapping("/batches/{batchId}/progress")
    @Operation(summary = "Live progress of a promotion batch")
    public ResponseEntity<ApiResponse<PromotionBatchService.BatchResponse>> batchProgress(
            @PathVariable Long batchId) {

        return ResponseEntity.ok(ApiResponse.success(
                batches.get(batchId), "Batch progress retrieved successfully"));
    }

    // --- reads ---------------------------------------------------------------

    @GetMapping("/students/{academicYearId}")
    @ApiCache(ttlSeconds = 180, varyBySchool = true, tags = {"promotions"})
    @Operation(summary = "Recorded promotion outcomes for an academic year")
    public ResponseEntity<ApiResponse<LaravelPage<PromotionService.PromotionResponse>>> students(
            @PathVariable Long academicYearId,
            @RequestParam(required = false) String status,
            @RequestParam(name = "class_id", required = false) Long classId,
            @RequestParam(name = "page", defaultValue = "1") int page,
            @RequestParam(name = "per_page", defaultValue = "15") int perPage,
            HttpServletRequest request) {

        var result = promotions.list(academicYearId, status, classId, page - 1, perPage);
        return ResponseEntity.ok(ApiResponse.success(
                LaravelPage.from(result, RequestPagination.requestUrl(request),
                        RequestPagination.queryParams(request)),
                "Student promotions retrieved successfully"));
    }

    @GetMapping("/statistics/{academicYearId}")
    @ApiCache(ttlSeconds = 180, varyBySchool = true, tags = {"promotions"})
    @Operation(summary = "Promotion outcome counts for an academic year")
    public ResponseEntity<ApiResponse<Map<String, Object>>> statistics(
            @PathVariable Long academicYearId) {

        return ResponseEntity.ok(ApiResponse.success(
                promotions.statistics(academicYearId),
                "Promotion statistics retrieved successfully"));
    }

    // --- overrides -----------------------------------------------------------

    /**
     * Replaces an evaluated outcome by hand.
     *
     * <p>A reason is mandatory. The source's validation does not require one, but
     * an unexplained override of a decision about a child's year is not something
     * to leave unauditable (A52).
     */
    @PostMapping("/{promotionId}/override")
    @Operation(summary = "Manually override a promotion outcome")
    public ResponseEntity<ApiResponse<PromotionService.PromotionResponse>> override(
            @PathVariable Long promotionId,
            @Valid @RequestBody OverrideBody body,
            @AuthenticationPrincipal AuthenticatedUser principal) {

        return ResponseEntity.ok(ApiResponse.success(
                promotions.override(promotionId, body.promotion_status(), body.to_class_id(),
                        body.override_reason(), principal == null ? null : principal.userId()),
                "Promotion decision overridden successfully"));
    }
}
