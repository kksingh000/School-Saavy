package com.schoolsaavy.importing.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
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
import java.util.Map;

/**
 * {@code student_imports} — one upload of a student CSV.
 *
 * <p>The row is the progress record and the audit trail: who uploaded what file,
 * when, and how many rows survived. Rows that failed are kept individually in
 * {@link StudentImportError} so a person can fix the spreadsheet and re-upload
 * just those.
 */
@Entity
@Table(name = "student_imports")
public class StudentImport extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** The name the file was uploaded under, for the admin's benefit. */
    @Column(name = "file_name", nullable = false)
    private String fileName;

    /** The storage key, not a URL — see {@code MediaStorage} for the same idea. */
    @Column(name = "file_path", nullable = false)
    private String filePath;

    @Column(name = "file_size", nullable = false)
    private long fileSize;

    @Convert(converter = ImportStatus.ImportStatusConverter.class)
    @Column(name = "status", nullable = false)
    private ImportStatus status = ImportStatus.PENDING;

    @Column(name = "total_rows", nullable = false)
    private int totalRows;

    @Column(name = "processed_rows", nullable = false)
    private int processedRows;

    @Column(name = "success_count", nullable = false)
    private int successCount;

    @Column(name = "failed_count", nullable = false)
    private int failedCount;

    /** Free-form outcome detail: header problems, a fatal error, timings. */
    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "summary", columnDefinition = "json")
    private Map<String, Object> summary;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    public StudentImport() {
    }

    // --- lifecycle -----------------------------------------------------------

    public void markProcessing(int totalRows) {
        this.status = ImportStatus.PROCESSING;
        this.totalRows = totalRows;
        this.startedAt = LocalDateTime.now();
    }

    /** Records one row's outcome against the running counters. */
    public void recordRow(boolean succeeded) {
        this.processedRows++;
        if (succeeded) {
            this.successCount++;
        } else {
            this.failedCount++;
        }
    }

    /**
     * Closes the run.
     *
     * <p>{@code completed} even when rows were rejected — a file where half the
     * rows failed still finished. {@code failed} is for the run itself breaking.
     */
    public void markCompleted() {
        this.status = ImportStatus.COMPLETED;
        this.completedAt = LocalDateTime.now();
    }

    public void markFailed(Map<String, Object> summary) {
        this.status = ImportStatus.FAILED;
        this.summary = summary;
        this.completedAt = LocalDateTime.now();
    }

    public void markCancelled() {
        this.status = ImportStatus.CANCELLED;
        this.completedAt = LocalDateTime.now();
    }

    /**
     * Progress as a percentage.
     *
     * <p>A run with no rows is complete rather than a division by zero.
     */
    public int progressPercentage() {
        if (totalRows <= 0) {
            return status.isTerminal() ? 100 : 0;
        }
        return Math.min(100, (processedRows * 100) / totalRows);
    }

    // --- accessors -----------------------------------------------------------

    public School getSchool() { return school; }

    public void setSchool(School school) { this.school = school; }

    public User getUser() { return user; }

    public void setUser(User user) { this.user = user; }

    public String getFileName() { return fileName; }

    public void setFileName(String fileName) { this.fileName = fileName; }

    public String getFilePath() { return filePath; }

    public void setFilePath(String filePath) { this.filePath = filePath; }

    public long getFileSize() { return fileSize; }

    public void setFileSize(long fileSize) { this.fileSize = fileSize; }

    public ImportStatus getStatus() { return status; }

    public void setStatus(ImportStatus status) { this.status = status; }

    public int getTotalRows() { return totalRows; }

    public void setTotalRows(int totalRows) { this.totalRows = totalRows; }

    public int getProcessedRows() { return processedRows; }

    public void setProcessedRows(int processedRows) { this.processedRows = processedRows; }

    public int getSuccessCount() { return successCount; }

    public void setSuccessCount(int successCount) { this.successCount = successCount; }

    public int getFailedCount() { return failedCount; }

    public void setFailedCount(int failedCount) { this.failedCount = failedCount; }

    public Map<String, Object> getSummary() { return summary; }

    public void setSummary(Map<String, Object> summary) { this.summary = summary; }

    public LocalDateTime getStartedAt() { return startedAt; }

    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }

    public LocalDateTime getCompletedAt() { return completedAt; }

    public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }
}
