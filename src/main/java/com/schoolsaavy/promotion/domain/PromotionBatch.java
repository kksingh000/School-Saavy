package com.schoolsaavy.promotion.domain;

import com.schoolsaavy.academics.domain.AcademicYear;
import com.schoolsaavy.common.persistence.SoftDeletableEntity;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.User;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * {@code promotion_batches} — one run of the promotion evaluator over many
 * students.
 *
 * <p>The counters are the progress bar an admin watches, so they are maintained as
 * the run proceeds rather than only at the end. A batch that dies mid-run leaves
 * accurate partial counts, which is the point.
 */
@Entity
@Table(name = "promotion_batches")
public class PromotionBatch extends SoftDeletableEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "academic_year_id", nullable = false)
    private AcademicYear academicYear;

    @Column(name = "batch_name", nullable = false)
    private String batchName;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Convert(converter = BatchStatus.BatchStatusConverter.class)
    @Column(name = "status", nullable = false)
    private BatchStatus status = BatchStatus.CREATED;

    @Column(name = "total_students", nullable = false)
    private int totalStudents;

    @Column(name = "processed_students", nullable = false)
    private int processedStudents;

    @Column(name = "promoted_students", nullable = false)
    private int promotedStudents;

    @Column(name = "failed_students", nullable = false)
    private int failedStudents;

    @Column(name = "pending_students", nullable = false)
    private int pendingStudents;

    /** Which classes the run covers, e.g. {@code {"class_ids": [1, 2]}}. */
    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "class_filters", columnDefinition = "json")
    private Map<String, Object> classFilters;

    /**
     * Explicit destinations, overriding {@link ClassPromotionMapping}.
     *
     * <p>Added later by {@code 2025_08_24_093724}, for a run that promotes into
     * classes the mapping table does not describe.
     */
    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "target_class_ids", columnDefinition = "json")
    private List<Long> targetClassIds;

    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "processing_log", columnDefinition = "json")
    private List<Map<String, Object>> processingLog;

    @Column(name = "error_log", columnDefinition = "TEXT")
    private String errorLog;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "created_by", nullable = false)
    private User createdBy;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "processed_by")
    private User processedBy;

    @Column(name = "processing_started_at")
    private LocalDateTime processingStartedAt;

    @Column(name = "processing_completed_at")
    private LocalDateTime processingCompletedAt;

    public PromotionBatch() {
    }

    // --- lifecycle -----------------------------------------------------------

    public void markProcessing(User processor) {
        this.status = BatchStatus.PROCESSING;
        this.processedBy = processor;
        this.processingStartedAt = LocalDateTime.now();
    }

    /**
     * Records one student's outcome against the running totals.
     *
     * <p>{@code promoted} counts both outright and conditional promotions, since
     * both move the student on; {@code pending} counts students the run could not
     * decide about — no criteria configured, or no performance data.
     */
    public void recordOutcome(PromotionStatus outcome) {
        this.processedStudents++;
        switch (outcome) {
            case PROMOTED, CONDITIONALLY_PROMOTED -> this.promotedStudents++;
            case FAILED -> this.failedStudents++;
            default -> this.pendingStudents++;
        }
    }

    /**
     * Closes the run.
     *
     * <p>{@code completed} even when some students failed — a student failing is a
     * result, not a batch error. {@code failed} is reserved for the run itself
     * breaking.
     */
    public void markCompleted() {
        this.status = BatchStatus.COMPLETED;
        this.processingCompletedAt = LocalDateTime.now();
    }

    public void markFailed(String error) {
        this.status = BatchStatus.FAILED;
        this.errorLog = error;
        this.processingCompletedAt = LocalDateTime.now();
    }

    /**
     * Progress as a percentage, for the live tracking endpoint.
     *
     * <p>A batch with no students is complete rather than a division by zero.
     */
    public int progressPercentage() {
        if (totalStudents <= 0) {
            return 100;
        }
        return Math.min(100, (processedStudents * 100) / totalStudents);
    }

    // --- accessors -----------------------------------------------------------

    public School getSchool() { return school; }

    public void setSchool(School school) { this.school = school; }

    public AcademicYear getAcademicYear() { return academicYear; }

    public void setAcademicYear(AcademicYear academicYear) { this.academicYear = academicYear; }

    public String getBatchName() { return batchName; }

    public void setBatchName(String batchName) { this.batchName = batchName; }

    public String getDescription() { return description; }

    public void setDescription(String description) { this.description = description; }

    public BatchStatus getStatus() { return status; }

    public void setStatus(BatchStatus status) { this.status = status; }

    public int getTotalStudents() { return totalStudents; }

    public void setTotalStudents(int value) { this.totalStudents = value; }

    public int getProcessedStudents() { return processedStudents; }

    public void setProcessedStudents(int value) { this.processedStudents = value; }

    public int getPromotedStudents() { return promotedStudents; }

    public void setPromotedStudents(int value) { this.promotedStudents = value; }

    public int getFailedStudents() { return failedStudents; }

    public void setFailedStudents(int value) { this.failedStudents = value; }

    public int getPendingStudents() { return pendingStudents; }

    public void setPendingStudents(int value) { this.pendingStudents = value; }

    public Map<String, Object> getClassFilters() { return classFilters; }

    public void setClassFilters(Map<String, Object> value) { this.classFilters = value; }

    public List<Long> getTargetClassIds() { return targetClassIds; }

    public void setTargetClassIds(List<Long> value) { this.targetClassIds = value; }

    public List<Map<String, Object>> getProcessingLog() { return processingLog; }

    public void setProcessingLog(List<Map<String, Object>> value) { this.processingLog = value; }

    public String getErrorLog() { return errorLog; }

    public void setErrorLog(String value) { this.errorLog = value; }

    public User getCreatedBy() { return createdBy; }

    public void setCreatedBy(User value) { this.createdBy = value; }

    public User getProcessedBy() { return processedBy; }

    public void setProcessedBy(User value) { this.processedBy = value; }

    public LocalDateTime getProcessingStartedAt() { return processingStartedAt; }

    public void setProcessingStartedAt(LocalDateTime value) { this.processingStartedAt = value; }

    public LocalDateTime getProcessingCompletedAt() { return processingCompletedAt; }

    public void setProcessingCompletedAt(LocalDateTime value) { this.processingCompletedAt = value; }
}
