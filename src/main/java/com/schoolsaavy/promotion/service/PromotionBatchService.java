package com.schoolsaavy.promotion.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.promotion.domain.PromotionBatch;
import com.schoolsaavy.promotion.domain.PromotionStatus;
import com.schoolsaavy.promotion.repository.PromotionBatchRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Runs the promotion evaluator across many students.
 *
 * <p>Ports {@code ProcessBulkPromotionEvaluation}. Runs synchronously rather than
 * on a queue: the batch row <em>is</em> the progress record, so an admin watching
 * the progress endpoint sees the same thing either way, and a synchronous run
 * cannot be silently lost by a worker that never picks it up.
 *
 * <h2>Per-student transactions</h2>
 * Each student is evaluated and committed on its own, so a run that dies part-way
 * leaves accurate counters and the students already processed keep their outcomes.
 * The boundaries live in {@link PromotionBatchWriter} — Spring's
 * {@code @Transactional} does not apply to self-invoked methods.
 *
 * <h2>A49 — no concurrency guard in the source</h2>
 * Two runs over the same academic year write to the same
 * {@code student_promotions} rows, interleaving their verdicts. {@link #start}
 * refuses to begin a second while one is {@code queued} or {@code processing}.
 */
@Service
public class PromotionBatchService {

    private static final Logger log = LoggerFactory.getLogger(PromotionBatchService.class);

    private final PromotionBatchRepository batches;
    private final PromotionBatchWriter writer;
    private final PromotionService promotionService;

    public PromotionBatchService(PromotionBatchRepository batches,
                                 PromotionBatchWriter writer,
                                 PromotionService promotionService) {
        this.batches = batches;
        this.writer = writer;
        this.promotionService = promotionService;
    }

    @JsonPropertyOrder({"id", "batch_name", "description", "academic_year_id", "status",
            "total_students", "processed_students", "promoted_students",
            "failed_students", "pending_students", "progress_percentage",
            "error_log", "created_by", "processed_by",
            "processing_started_at", "processing_completed_at",
            "created_at", "updated_at"})
    public record BatchResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("batch_name") String batchName,
            @JsonProperty("description") String description,
            @JsonProperty("academic_year_id") Long academicYearId,
            @JsonProperty("status") String status,
            @JsonProperty("total_students") int totalStudents,
            @JsonProperty("processed_students") int processedStudents,
            @JsonProperty("promoted_students") int promotedStudents,
            @JsonProperty("failed_students") int failedStudents,
            @JsonProperty("pending_students") int pendingStudents,
            @JsonProperty("progress_percentage") int progressPercentage,
            @JsonProperty("error_log") String errorLog,
            @JsonProperty("created_by") Long createdBy,
            @JsonProperty("processed_by") Long processedBy,
            @JsonProperty("processing_started_at") LocalDateTime processingStartedAt,
            @JsonProperty("processing_completed_at") LocalDateTime processingCompletedAt,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    public record StartInput(
            Long academicYearId,
            String batchName,
            String description,
            List<Long> classIds,
            List<Long> targetClassIds
    ) {}

    /**
     * Creates a batch and runs it to completion.
     *
     * <p>Refuses when a run is already under way for the year (A49).
     */
    public BatchResponse start(StartInput input, Long userId) {
        Long schoolId = TenantContext.requireSchoolId();

        if (batches.hasRunInProgress(schoolId, input.academicYearId())) {
            throw new ApiExceptions.BusinessRule(
                    "A promotion batch is already running for this academic year.");
        }

        List<Long> studentIds = writer.studentsToEvaluate(input.classIds());
        PromotionBatch batch = writer.create(input, studentIds.size(), userId);

        run(batch.getId(), input.academicYearId(), studentIds, input.targetClassIds(), userId);

        return get(batch.getId());
    }

    /**
     * Evaluates each student, updating the batch as it goes.
     *
     * <p>Counters are written per student rather than at the end, so the progress
     * endpoint reflects reality while the run is under way — which is the only
     * reason that endpoint exists.
     */
    private void run(Long batchId, Long academicYearId, List<Long> studentIds,
                     List<Long> targetClassIds, Long userId) {
        writer.markProcessing(batchId, userId);

        try {
            for (Long studentId : studentIds) {
                writer.recordOutcome(batchId, evaluateOne(studentId, academicYearId,
                        targetClassIds, userId));
            }
            writer.complete(batchId);

        } catch (RuntimeException e) {
            // Reserved for the run itself breaking — a student failing evaluation
            // is handled below and is a result, not a batch error.
            log.error("Promotion batch {} failed", batchId, e);
            writer.fail(batchId, e.getMessage());
            throw e;
        }
    }

    /**
     * Evaluates one student, turning any problem into a {@code pending} outcome.
     *
     * <p>A student with no criteria configured for their class, or no active
     * enrolment, should not abort the run: the batch finishes and reports how many
     * it could not decide, which is more useful than stopping at the first gap in
     * configuration.
     */
    private PromotionStatus evaluateOne(Long studentId, Long academicYearId,
                                        List<Long> targetClassIds, Long userId) {
        try {
            var result = promotionService.evaluateStudent(
                    studentId, academicYearId, userId, targetClassIds);
            return PromotionStatus.fromValue(result.promotionStatus());

        } catch (RuntimeException e) {
            log.warn("Could not evaluate student {}: {}", studentId, e.getMessage());
            return PromotionStatus.PENDING;
        }
    }

    // --- reads ---------------------------------------------------------------

    @Transactional(readOnly = true)
    public BatchResponse get(Long batchId) {
        Long schoolId = TenantContext.requireSchoolId();
        return toResponse(batches.findByIdAndSchoolId(batchId, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\PromotionBatch", batchId)));
    }

    @Transactional(readOnly = true)
    public Page<BatchResponse> list(Long academicYearId, int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return batches.findForYear(schoolId, academicYearId, PageRequest.of(page, perPage))
                .map(PromotionBatchService::toResponse);
    }

    private static BatchResponse toResponse(PromotionBatch b) {
        return new BatchResponse(
                b.getId(), b.getBatchName(), b.getDescription(),
                b.getAcademicYear().getId(),
                b.getStatus() == null ? null : b.getStatus().getValue(),
                b.getTotalStudents(), b.getProcessedStudents(), b.getPromotedStudents(),
                b.getFailedStudents(), b.getPendingStudents(), b.progressPercentage(),
                b.getErrorLog(),
                b.getCreatedBy() == null ? null : b.getCreatedBy().getId(),
                b.getProcessedBy() == null ? null : b.getProcessedBy().getId(),
                b.getProcessingStartedAt(), b.getProcessingCompletedAt(),
                b.getCreatedAt(), b.getUpdatedAt());
    }
}
