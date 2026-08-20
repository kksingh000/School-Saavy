package com.schoolsaavy.importing.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.importing.domain.ImportStatus;
import com.schoolsaavy.importing.domain.StudentImport;
import com.schoolsaavy.importing.domain.StudentImportError;
import com.schoolsaavy.importing.repository.StudentImportErrorRepository;
import com.schoolsaavy.importing.repository.StudentImportRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.InputStream;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bulk student import from a CSV.
 *
 * <p>Runs synchronously, like the promotion batch and for the same reason: the
 * {@code student_imports} row is the progress record either way, and a synchronous
 * run cannot be silently lost by a worker that never picks it up.
 *
 * <p>Parsing lives in {@link CsvReader} and validation in {@link StudentImportRow},
 * both pure and separately tested. This class owns the run: creating the record,
 * writing students, and keeping the counters honest.
 *
 * <h2>Per-row transactions</h2>
 * Each row commits on its own. A file of five hundred students where row 300 has a
 * duplicate admission number imports the other 499 and reports the one, rather than
 * rolling back the lot — which is what a single enclosing transaction would do.
 */
@Service
public class StudentImportService {

    private static final Logger log = LoggerFactory.getLogger(StudentImportService.class);

    /**
     * Row ceiling for one upload.
     *
     * <p>Generous for a school — the largest plausible intake is a few thousand —
     * while stopping a single request from occupying a thread indefinitely.
     */
    static final int MAX_ROWS = 5_000;

    private final StudentImportRepository imports;
    private final StudentImportErrorRepository errors;
    private final StudentImportWriter writer;

    public StudentImportService(StudentImportRepository imports,
                                StudentImportErrorRepository errors,
                                StudentImportWriter writer) {
        this.imports = imports;
        this.errors = errors;
        this.writer = writer;
    }

    @JsonPropertyOrder({"id", "file_name", "file_size", "status", "total_rows",
            "processed_rows", "success_count", "failed_count", "progress_percentage",
            "summary", "uploaded_by", "started_at", "completed_at",
            "created_at", "updated_at"})
    public record ImportResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("file_name") String fileName,
            @JsonProperty("file_size") long fileSize,
            @JsonProperty("status") String status,
            @JsonProperty("total_rows") int totalRows,
            @JsonProperty("processed_rows") int processedRows,
            @JsonProperty("success_count") int successCount,
            @JsonProperty("failed_count") int failedCount,
            @JsonProperty("progress_percentage") int progressPercentage,
            @JsonProperty("summary") Map<String, Object> summary,
            @JsonProperty("uploaded_by") Long uploadedBy,
            @JsonProperty("started_at") LocalDateTime startedAt,
            @JsonProperty("completed_at") LocalDateTime completedAt,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    @JsonPropertyOrder({"id", "row_number", "row_data", "errors"})
    public record ErrorResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("row_number") int rowNumber,
            @JsonProperty("row_data") Map<String, String> rowData,
            @JsonProperty("errors") List<String> errors
    ) {}

    /**
     * Imports a file.
     *
     * <p>Refuses while another import is running for the school: two concurrent
     * imports of overlapping files race on the admission-number unique key, and the
     * loser's rows fail for a reason unrelated to their data.
     */
    public ImportResponse importFile(String fileName, long fileSize, String storageKey,
                                     InputStream content, Long userId) {
        Long schoolId = TenantContext.requireSchoolId();

        if (imports.hasRunInProgress(schoolId)) {
            throw new ApiExceptions.BusinessRule(
                    "An import is already running for this school. Wait for it to finish.");
        }

        StudentImport record = writer.create(fileName, fileSize, storageKey, userId);

        CsvReader.Parsed parsed;
        try {
            parsed = CsvReader.read(content, MAX_ROWS);
        } catch (RuntimeException e) {
            // A header or format problem is a failure of the run, not of any row.
            Map<String, Object> summary = new LinkedHashMap<>();
            summary.put("error", e.getMessage());
            writer.fail(record.getId(), summary);

            log.warn("Import {} rejected: {}", record.getId(), e.getMessage());
            throw e;
        }

        return run(record.getId(), parsed);
    }

    /**
     * Processes every row.
     *
     * <p>Counters are written per row so the progress endpoint shows real progress
     * during the run rather than jumping at the end.
     */
    private ImportResponse run(Long importId, CsvReader.Parsed parsed) {
        writer.markProcessing(importId, parsed.rows().size());

        int rowNumber = 1;   // the header is row 1, matching a spreadsheet
        for (Map<String, String> values : parsed.rows()) {
            rowNumber++;

            var result = StudentImportRow.parse(values);

            if (!result.isValid()) {
                writer.recordFailure(importId, rowNumber, values, result.errors());
                continue;
            }

            try {
                writer.persistStudent(importId, result.row());
                writer.recordSuccess(importId);

            } catch (RuntimeException e) {
                // A duplicate admission number, an unknown class — reported
                // against the row rather than aborting the file.
                writer.recordFailure(importId, rowNumber, values,
                        List.of(e.getMessage() == null ? "Could not import this row" : e.getMessage()));
            }
        }

        writer.complete(importId);

        ImportResponse finished = get(importId);
        log.info("Import {} completed: {} of {} rows imported, {} rejected",
                importId, finished.successCount(), finished.totalRows(), finished.failedCount());
        return finished;
    }

    // --- reads and lifecycle -------------------------------------------------

    @Transactional(readOnly = true)
    public ImportResponse get(Long importId) {
        Long schoolId = TenantContext.requireSchoolId();
        return toResponse(imports.findByIdAndSchoolId(importId, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\StudentImport", importId)));
    }

    @Transactional(readOnly = true)
    public Page<ImportResponse> list(int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return imports.findForSchool(schoolId, PageRequest.of(page, perPage))
                .map(StudentImportService::toResponse);
    }

    /** The rejected rows, in file order, with their original cells. */
    @Transactional(readOnly = true)
    public Page<ErrorResponse> errorsFor(Long importId, int page, int perPage) {
        get(importId);   // tenant check
        return errors.findByStudentImportIdOrderByRowNumberAsc(importId, PageRequest.of(page, perPage))
                .map(StudentImportService::toResponse);
    }

    /**
     * Cancels a run.
     *
     * <p>Only a pending or processing run can be cancelled. Since the run is
     * synchronous, this is mainly for a record left {@code processing} by a crash —
     * without it, {@code hasRunInProgress} would block every future import.
     */
    @Transactional
    public ImportResponse cancel(Long importId) {
        Long schoolId = TenantContext.requireSchoolId();
        StudentImport record = imports.findByIdAndSchoolId(importId, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\StudentImport", importId));

        if (!record.getStatus().isCancellable()) {
            throw new ApiExceptions.BusinessRule(
                    "Only a pending or processing import can be cancelled.");
        }

        record.markCancelled();
        return toResponse(imports.save(record));
    }

    /**
     * Deletes an import record and its error rows.
     *
     * <p>Does <b>not</b> remove the students it created. Undoing an import by
     * deleting students would destroy anything attached to them since — attendance,
     * fees, results — and the source does not attempt it either.
     */
    @Transactional
    public void delete(Long importId) {
        Long schoolId = TenantContext.requireSchoolId();
        StudentImport record = imports.findByIdAndSchoolId(importId, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\StudentImport", importId));

        if (record.getStatus() == ImportStatus.PROCESSING) {
            throw new ApiExceptions.BusinessRule("Cannot delete an import that is running.");
        }

        errors.deleteByStudentImportId(importId);
        imports.delete(record);
    }

    /** The CSV template, headers only. */
    public String template() {
        return String.join(",", StudentImportRow.TEMPLATE_HEADERS) + "\n";
    }

    // --- mapping -------------------------------------------------------------

    private static ImportResponse toResponse(StudentImport i) {
        return new ImportResponse(
                i.getId(), i.getFileName(), i.getFileSize(),
                i.getStatus() == null ? null : i.getStatus().getValue(),
                i.getTotalRows(), i.getProcessedRows(), i.getSuccessCount(), i.getFailedCount(),
                i.progressPercentage(), i.getSummary(),
                i.getUser() == null ? null : i.getUser().getId(),
                i.getStartedAt(), i.getCompletedAt(),
                i.getCreatedAt(), i.getUpdatedAt());
    }

    private static ErrorResponse toResponse(StudentImportError e) {
        return new ErrorResponse(e.getId(), e.getRowNumber(), e.getRowData(), e.getErrors());
    }
}
