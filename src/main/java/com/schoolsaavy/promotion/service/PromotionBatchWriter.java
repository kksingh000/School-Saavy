package com.schoolsaavy.promotion.service;

import com.schoolsaavy.academics.repository.AcademicYearRepository;
import com.schoolsaavy.academics.repository.ClassStudentRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.identity.repository.UserRepository;
import com.schoolsaavy.promotion.domain.BatchStatus;
import com.schoolsaavy.promotion.domain.PromotionBatch;
import com.schoolsaavy.promotion.domain.PromotionStatus;
import com.schoolsaavy.promotion.repository.PromotionBatchRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The transactional units of a promotion batch run.
 *
 * <p>A separate bean from {@link PromotionBatchService} for the same reason
 * {@code NotificationDeliveryWriter} is separate from its sender: Spring applies
 * {@code @Transactional} through a proxy, so a method calling another method on
 * <em>itself</em> never reaches the proxy and the annotation is silently ignored.
 * A run that orchestrates several distinct transactions has to put them on another
 * bean to actually get them.
 *
 * <p>Each counter update commits on its own, which is what makes the progress
 * endpoint show real progress rather than nothing until the run ends.
 */
@Service
public class PromotionBatchWriter {

    private static final Logger log = LoggerFactory.getLogger(PromotionBatchWriter.class);

    private final PromotionBatchRepository batches;
    private final ClassStudentRepository enrolments;
    private final AcademicYearRepository academicYears;
    private final SchoolRepository schools;
    private final UserRepository users;

    public PromotionBatchWriter(PromotionBatchRepository batches,
                                ClassStudentRepository enrolments,
                                AcademicYearRepository academicYears,
                                SchoolRepository schools,
                                UserRepository users) {
        this.batches = batches;
        this.enrolments = enrolments;
        this.academicYears = academicYears;
        this.schools = schools;
        this.users = users;
    }

    /**
     * Which students a run covers.
     *
     * <p>Actively enrolled students in the named classes, or across the school when
     * none is named. A student with no active enrolment cannot be promoted from
     * anywhere, so they are excluded rather than counted and then skipped — which
     * would leave the batch's total permanently ahead of its processed count.
     */
    @Transactional(readOnly = true)
    public List<Long> studentsToEvaluate(List<Long> classIds) {
        Long schoolId = TenantContext.requireSchoolId();

        return classIds == null || classIds.isEmpty()
                ? enrolments.findActiveStudentIdsForSchool(schoolId)
                : enrolments.findActiveStudentIdsInClasses(schoolId, classIds);
    }

    @Transactional
    public PromotionBatch create(PromotionBatchService.StartInput input,
                                 int totalStudents, Long userId) {
        Long schoolId = TenantContext.requireSchoolId();

        PromotionBatch batch = new PromotionBatch();
        batch.setSchool(schools.getReferenceById(schoolId));
        batch.setAcademicYear(academicYears.findById(input.academicYearId())
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "academic_year_id", "The selected academic year id is invalid.")));
        batch.setBatchName(input.batchName() == null || input.batchName().isBlank()
                ? "Promotion run " + LocalDateTime.now()
                : input.batchName());
        batch.setDescription(input.description());
        batch.setCreatedBy(users.getReferenceById(userId));
        batch.setTotalStudents(totalStudents);
        batch.setTargetClassIds(input.targetClassIds());

        if (input.classIds() != null && !input.classIds().isEmpty()) {
            Map<String, Object> filters = new LinkedHashMap<>();
            filters.put("class_ids", input.classIds());
            batch.setClassFilters(filters);
        }

        batch.setStatus(BatchStatus.QUEUED);
        return batches.save(batch);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markProcessing(Long batchId, Long userId) {
        batches.findById(batchId).ifPresent(batch -> {
            batch.markProcessing(users.getReferenceById(userId));
            batches.save(batch);
        });
    }

    /**
     * Records one student's outcome.
     *
     * <p>{@code REQUIRES_NEW} so the counter is visible to the progress endpoint
     * immediately, rather than only when the whole run commits.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordOutcome(Long batchId, PromotionStatus outcome) {
        batches.findById(batchId).ifPresent(batch -> {
            batch.recordOutcome(outcome);
            batches.save(batch);
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(Long batchId) {
        batches.findById(batchId).ifPresent(batch -> {
            batch.markCompleted();
            batches.save(batch);
            log.info("Promotion batch {} completed: {} processed, {} promoted, {} failed, {} pending",
                    batchId, batch.getProcessedStudents(), batch.getPromotedStudents(),
                    batch.getFailedStudents(), batch.getPendingStudents());
        });
    }

    /** Marks the run itself as broken, as distinct from students failing. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void fail(Long batchId, String error) {
        batches.findById(batchId).ifPresent(batch -> {
            batch.markFailed(error);
            batches.save(batch);
        });
    }

    @Transactional(readOnly = true)
    public Long academicYearOf(Long batchId) {
        return batches.findById(batchId)
                .map(b -> b.getAcademicYear().getId())
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\PromotionBatch", batchId));
    }
}
